package org.yanyuan.volunteer.account.controller;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.service.AuthService;

@RestController
public class AuthController {
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final int MAX_ATTEMPTS_PER_MINUTE = 10;
    private final Cache<String, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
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

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> registrationFailed(Exception exception) {
        var error = error("INTERNAL_ERROR", "注册失败，请稍后重试", null);
        log.error("AUTH-01 failed, traceId={}, exception={}", error.traceId(), exception.getClass().getName());
        return ResponseEntity.internalServerError().body(error);
    }

    private static ApiError error(String code, String message, String field) {
        return new ApiError(code, message, field, UUID.randomUUID(), List.of());
    }

    private record Issue(String field, String message) {}
    private record ApiError(String code, String message, String field, UUID traceId, List<Issue> details) {}
}
