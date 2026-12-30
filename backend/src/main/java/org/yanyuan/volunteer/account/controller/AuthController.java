package org.yanyuan.volunteer.account.controller;

import java.time.Duration;
import java.util.Comparator;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.service.AuthService;

@RestController
public class AuthController {
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final int MAX_ATTEMPTS_PER_MINUTE = 10;
    private static final int MAX_CONSECUTIVE_FAILURES = 5;
    private final Cache<String, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();
    private final Cache<String, AtomicInteger> loginAttempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();
    private final Cache<String, FailureWindow> loginFailures;
    private final AuthService auth;
    private final boolean sessionCookieSecure;
    private final CookieCsrfTokenRepository csrfTokens;
    private final List<String> trustedProxyCidrs;
    private final Duration failureLockDuration;
    private final Ticker ticker;

    @Autowired
    public AuthController(AuthService auth,
                          @Value("${app.session.cookie-secure:false}") boolean sessionCookieSecure,
                          CookieCsrfTokenRepository csrfTokens,
                          @Value("${app.session.trusted-proxy-cidrs:}") String trustedProxyCidrs,
                          @Value("${app.session.login-failure-lock:15m}") Duration failureLockDuration) {
        this(auth, sessionCookieSecure, csrfTokens, trustedProxyCidrs, failureLockDuration, Ticker.systemTicker());
    }

    AuthController(AuthService auth, boolean sessionCookieSecure, CookieCsrfTokenRepository csrfTokens,
                   String trustedProxyCidrs, Duration failureLockDuration, Ticker ticker) {
        this.auth = auth;
        this.sessionCookieSecure = sessionCookieSecure;
        this.csrfTokens = csrfTokens;
        this.trustedProxyCidrs = Arrays.stream(trustedProxyCidrs.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList();
        this.failureLockDuration = failureLockDuration;
        this.ticker = ticker;
        Duration failureRetention = failureLockDuration.compareTo(Duration.ofMinutes(15)) > 0
                ? failureLockDuration : Duration.ofMinutes(15);
        this.loginFailures = Caffeine.newBuilder().ticker(ticker).maximumSize(10_000)
                .expireAfterAccess(failureRetention).build();
    }

    // AUTH-01 / UC-01
    @Operation(operationId = "registerAccount", summary = "AUTH-01 邮箱注册",
            description = "注册成功获得 PARTICIPANT 角色，档案待完善。页面自动携带 CSRF 令牌。",
            tags = "账号与登录")
    @ApiResponse(responseCode = "201", description = "注册成功",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthService.Me.class)))
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST 请求格式错误",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "CSRF 令牌缺失或无效", content = @Content)
    @ApiResponse(responseCode = "409", description = "DUPLICATE_ACCOUNT 邮箱已注册",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "422", description = "FIELD_INVALID 字段校验失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS 注册请求过于频繁",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "500", description = "INTERNAL_ERROR 注册失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/api/v1/auth/register")
    public ResponseEntity<?> registerAccount(@Valid @RequestBody RegisterRequest request) {
        if (attempts.get(request.accountName(), key -> new AtomicInteger())
                .incrementAndGet() > MAX_ATTEMPTS_PER_MINUTE) {
            return ResponseEntity.status(429).header(HttpHeaders.RETRY_AFTER, "60")
                    .body(error("TOO_MANY_ATTEMPTS", "注册请求过于频繁，请稍后重试", null));
        }
        var account = auth.register(request);
        if (account.isEmpty()) {
            return ResponseEntity.status(409)
                    .body(error("DUPLICATE_ACCOUNT", "该邮箱已注册，请更换邮箱", "accountName"));
        }
        return ResponseEntity.status(201).body(account.get());
    }

    // AUTH-02 / UC-02
    @Operation(operationId = "loginWithPassword", summary = "AUTH-02 密码登录",
            description = "成功建立 YY_SESSION 会话。错误凭据不区分账号不存在和密码错误。",
            tags = "账号与登录")
    @ApiResponse(responseCode = "200", description = "登录成功，已建立会话",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = AuthService.SessionInfo.class)))
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST 请求格式错误",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS 凭据错误",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "ACCOUNT_BANNED 或 ADMIN_ENTRY_REQUIRED",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "422", description = "FIELD_INVALID 字段校验失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS 登录失败过多",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<?> loginWithPassword(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        return login(request, httpRequest, httpResponse, () -> auth.loginUser(request));
    }

    // AUTH-06 / UC-02
    @Operation(operationId = "loginAsAdministrator", summary = "AUTH-06 运营者独立入口登录",
            description = "仅有效 ADMIN 账号可登录；入口由服务端路由指定。成功签发 YY_SESSION 并轮换 CSRF 令牌。",
            tags = "账号与登录")
    @ApiResponse(responseCode = "200", description = "管理入口会话，entry 为 ADMIN",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthService.SessionInfo.class)))
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST 请求格式错误",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS 凭据错误",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "ACCOUNT_BANNED、ADMIN_ENTRY_REQUIRED 或 CSRF 校验失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "422", description = "FIELD_INVALID 字段校验失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "429", description = "TOO_MANY_ATTEMPTS 请求过于频繁",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "500", description = "INTERNAL_ERROR 登录失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/api/v1/admin/auth/login")
    public ResponseEntity<?> loginAsAdministrator(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        return login(request, httpRequest, httpResponse, () -> auth.loginAsAdministrator(request));
    }

    private ResponseEntity<?> login(LoginRequest request, HttpServletRequest httpRequest,
                                    HttpServletResponse httpResponse, Supplier<AuthService.LoginResult> authenticate) {
        // 在验证凭据之前原子计数，账号与来源 IP 分别限流，包含正在处理的请求。
        String clientIp = clientIp(httpRequest);
        FailureWindow failureWindow = loginFailures.get(request.accountName(), key -> new FailureWindow());
        synchronized (failureWindow) {
            long now = ticker.read();
            if (failureWindow.lockedUntilNanos > 0 && failureWindow.lockedUntilNanos <= now) {
                failureWindow.failures = 0;
                failureWindow.lockedUntilNanos = 0;
            }
            long remainingLockNanos = failureWindow.lockedUntilNanos - now;
            if (remainingLockNanos > 0) {
                return tooManyLoginAttempts("连续登录失败次数过多，请稍后重试", retryAfterSeconds(remainingLockNanos));
            }
        }

        int ipAttempts = loginAttempts.get("ip:" + clientIp, key -> new AtomicInteger())
                .incrementAndGet();
        if (ipAttempts > MAX_ATTEMPTS_PER_MINUTE) {
            return tooManyLoginAttempts("登录请求过于频繁，请稍后重试");
        }
        int accountAttempts = loginAttempts.get("account:" + request.accountName(), key -> new AtomicInteger())
                .incrementAndGet();
        if (accountAttempts > MAX_ATTEMPTS_PER_MINUTE) {
            return tooManyLoginAttempts("登录请求过于频繁，请稍后重试");
        }

        synchronized (failureWindow) {
            long now = ticker.read();
            if (failureWindow.lockedUntilNanos > 0 && failureWindow.lockedUntilNanos <= now) {
                failureWindow.failures = 0;
                failureWindow.lockedUntilNanos = 0;
            }
            long remainingLockNanos = failureWindow.lockedUntilNanos - now;
            if (remainingLockNanos > 0) {
                return tooManyLoginAttempts("连续登录失败次数过多，请稍后重试", retryAfterSeconds(remainingLockNanos));
            }
            try {
                var result = authenticate.get();
                failureWindow.failures = 0;
                failureWindow.lockedUntilNanos = 0;
                csrfTokens.saveToken(csrfTokens.generateToken(httpRequest), httpRequest, httpResponse);
                ResponseCookie cookie = ResponseCookie.from("YY_SESSION", result.sessionToken())
                        .httpOnly(true).secure(sessionCookieSecure).sameSite("Lax").path("/")
                        .maxAge(Duration.between(java.time.Instant.now(), result.sessionInfo().expiresAt())).build();
                return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(result.sessionInfo());
            } catch (AuthService.LoginException exception) {
                if ("INVALID_CREDENTIALS".equals(exception.code())) {
                    failureWindow.failures++;
                    if (failureWindow.failures >= MAX_CONSECUTIVE_FAILURES) {
                        failureWindow.lockedUntilNanos = ticker.read() + failureLockDuration.toNanos();
                        // 从验证结束时刷新缓存，避免密码校验耗时缩短锁定期。
                        loginFailures.put(request.accountName(), failureWindow);
                    }
                }
                throw exception;
            }
        }
    }

    // AUTH-03 / UC-02
    @Operation(operationId = "logout", summary = "AUTH-03 退出登录",
            description = "通过 CSRF 校验后，无论会话是否存在均返回 204；清除登录 Cookie 并轮换 CSRF 令牌。",
            tags = "账号与登录")
    @ApiResponse(responseCode = "204", description = "退出成功，无响应体", content = @Content)
    @ApiResponse(responseCode = "403", description = "CSRF 令牌缺失或无效", content = @Content)
    @ApiResponse(responseCode = "500", description = "INTERNAL_ERROR 退出失败",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/api/v1/auth/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = "YY_SESSION", required = false) String sessionToken,
            HttpServletRequest request, HttpServletResponse response) {
        auth.logout(sessionToken);
        csrfTokens.saveToken(csrfTokens.generateToken(request), request, response);
        ResponseCookie cookie = ResponseCookie.from("YY_SESSION", "")
                .httpOnly(true)
                .secure(sessionCookieSecure)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }

    @Operation(operationId = "getCurrentUser", summary = "AUTH-07 查询当前用户",
            description = "通过 YY_SESSION 查询当前账号和有效角色。当前档案未实现，profileCompleted 为 false，displayName 暂不返回。",
            tags = "账号与登录")
    @ApiResponse(responseCode = "200", description = "当前用户",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AuthService.CurrentUser.class)))
    @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED 未登录或会话失效",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/api/v1/me")
    public ResponseEntity<AuthService.CurrentUser> getCurrentUser(
            @CookieValue(name = "YY_SESSION", required = false) String sessionToken) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(auth.current(sessionToken));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ApiError> unauthenticated() {
        return ResponseEntity.status(401).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(error("UNAUTHENTICATED", "请重新登录", null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidFields(MethodArgumentNotValidException exception) {
        var issues = exception.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField).thenComparing(FieldError::getCode))
                .map(error -> new Issue(error.getField(), error.getDefaultMessage()))
                .toList();
        Issue first = issues.getFirst();
        return ResponseEntity.unprocessableEntity().body(
                new ApiError("FIELD_INVALID", first.message(), first.field(), UUID.randomUUID(), issues));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> invalidRequest() {
        return ResponseEntity.badRequest().body(error("INVALID_REQUEST", "请求体格式错误", null));
    }

    @ExceptionHandler(AuthService.LoginException.class)
    ResponseEntity<ApiError> loginFailed(AuthService.LoginException exception, HttpServletRequest request) {
        ResponseEntity<ApiError> response = switch (exception.code()) {
            case "INVALID_CREDENTIALS" -> ResponseEntity.status(401)
                    .body(error("INVALID_CREDENTIALS", "邮箱或密码错误", null));
            case "ACCOUNT_BANNED" -> ResponseEntity.status(403)
                    .body(error("ACCOUNT_BANNED", "账号已被封禁", null));
            case "ADMIN_ENTRY_REQUIRED" -> ResponseEntity.status(403)
                    .body(error("ADMIN_ENTRY_REQUIRED", "账号与登录入口不匹配，请使用对应入口", null));
            default -> ResponseEntity.internalServerError()
                    .body(error("INTERNAL_ERROR", "登录失败，请稍后重试", null));
        };
        log.warn("Login failed, entry={}, failureCode={}, traceId={}",
                loginEntry(request), response.getBody().code(), response.getBody().traceId());
        return response;
    }

    private static String loginEntry(HttpServletRequest request) {
        return "/api/v1/admin/auth/login".equals(request.getRequestURI()) ? "ADMIN" : "USER";
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> requestFailed(Exception exception) {
        var error = error("INTERNAL_ERROR", "请求失败，请稍后重试", null);
        log.error("AUTH request failed, traceId={}, exception={}", error.traceId(), exception.getClass().getName());
        return ResponseEntity.internalServerError().body(error);
    }

    private ResponseEntity<ApiError> tooManyLoginAttempts(String message) {
        return tooManyLoginAttempts(message, 60);
    }

    private ResponseEntity<ApiError> tooManyLoginAttempts(String message, long retryAfterSeconds) {
        return ResponseEntity.status(429).header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds))
                .body(error("TOO_MANY_ATTEMPTS", message, null));
    }

    private static long retryAfterSeconds(long remainingNanos) {
        return Math.max(1, (remainingNanos + 999_999_999L) / 1_000_000_000L);
    }

    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (trustedProxyCidrs.stream().noneMatch(cidr -> contains(cidr, remote))) return remote;
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) return remote;
        var chain = new ArrayDeque<>(Arrays.stream(forwarded.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList());
        chain.addLast(remote);
        String candidate = remote;
        while (!chain.isEmpty()) {
            candidate = chain.removeLast();
            if (!isTrustedProxy(candidate)) return candidate;
        }
        return candidate;
    }

    private boolean isTrustedProxy(String address) {
        return trustedProxyCidrs.stream().anyMatch(cidr -> contains(cidr, address));
    }

    private static boolean contains(String cidr, String address) {
        try {
            String[] parts = cidr.split("/", 2);
            byte[] network = InetAddress.getByName(parts[0]).getAddress();
            byte[] target = InetAddress.getByName(address).getAddress();
            if (network.length != target.length) return false;
            int bits = parts.length == 1 ? network.length * 8 : Integer.parseInt(parts[1]);
            if (bits < 0 || bits > network.length * 8) return false;
            for (int i = 0; i < bits; i++) {
                int mask = 1 << (7 - i % 8);
                if ((network[i / 8] & mask) != (target[i / 8] & mask)) return false;
            }
            return true;
        } catch (UnknownHostException | NumberFormatException exception) {
            return false;
        }
    }

    private static final class FailureWindow {
        private int failures;
        private long lockedUntilNanos;
    }

    private static ApiError error(String code, String message, String field) {
        return new ApiError(code, message, field, UUID.randomUUID(), List.of());
    }

    private record Issue(String field, String message) {}
    private record ApiError(String code, String message, String field, UUID traceId, List<Issue> details) {}
}
