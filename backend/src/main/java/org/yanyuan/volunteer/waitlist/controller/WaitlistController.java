package org.yanyuan.volunteer.waitlist.controller;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationCreateRequest;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.waitlist.dto.WaitlistJoinResponse;
import org.yanyuan.volunteer.waitlist.service.WaitlistService;

@RestController
public class WaitlistController {
    private static final Logger log = LoggerFactory.getLogger(WaitlistController.class);
    private final WaitlistService waitlist;
    private final boolean enabled;

    public WaitlistController(WaitlistService waitlist, @Value("${app.waitlist.enabled}") boolean enabled) {
        this.waitlist = waitlist;
        this.enabled = enabled;
    }

    @Operation(operationId = "joinWaitlist", summary = "WL-01 加入候补队列", tags = "候补")
    @ApiResponse(responseCode = "201", content = @Content(schema =
            @Schema(implementation = WaitlistJoinResponse.class)))
    @PostMapping("/api/v1/opportunities/{opportunityId}/waitlist")
    public ResponseEntity<?> joinWaitlist(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId, @RequestHeader("Idempotency-Key") String requestKey,
            @RequestBody ApplicationCreateRequest request) {
        if (!enabled) return missing();
        UUID key;
        try {
            key = UUID.fromString(requestKey);
            if (!key.toString().equalsIgnoreCase(requestKey)) return malformed();
        } catch (IllegalArgumentException ex) {
            return malformed();
        }
        // 每次调用从事务代理进入。仅在暂时性故障已回滚后，使用原键重试一次。
        try {
            return response(waitlist.join(token, opportunityId, request, key));
        } catch (TransientDataAccessException retryable) {
            return response(waitlist.join(token, opportunityId, request, key));
        }
    }

    @Operation(operationId = "leaveWaitlist", summary = "WL-02 主动退出候补", tags = "候补")
    @ApiResponse(responseCode = "204", description = "已退出，后续序号由服务端重算")
    @DeleteMapping("/api/v1/opportunities/{opportunityId}/waitlist/me")
    public ResponseEntity<?> leaveWaitlist(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId) {
        if (!enabled) return missing();
        // 每次调用从事务代理进入。仅在暂时性故障已回滚后重试一次。
        try {
            return waitlist.leave(token, opportunityId)
                    ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
                    : missing();
        } catch (TransientDataAccessException retryable) {
            return waitlist.leave(token, opportunityId)
                    ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
                    : missing();
        }
    }

    @Operation(operationId = "listMyWaitlist", summary = "WL-03 查看我的候补", tags = "候补")
    @GetMapping("/api/v1/me/waitlist")
    public ResponseEntity<?> listMyWaitlist(@CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        if (!enabled) return missing();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(waitlist.listMine(token, page, size));
    }

    private ResponseEntity<?> missing() {
        return response(error(404, "RESOURCE_NOT_FOUND", "资源不存在"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestHeaderException.class})
    ResponseEntity<?> malformed() {
        return enabled ? response(error(400, "INVALID_REQUEST", "请求格式或幂等键无效")) : missing();
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> invalidParameter(MethodArgumentTypeMismatchException ex) {
        if ("opportunityId".equals(ex.getName()) && !enabled) return missing();
        return response(error(400, "INVALID_REQUEST", "请求参数类型错误", ex.getName(), java.util.List.of()));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<?> unauthenticated() {
        return response(error(401, "UNAUTHENTICATED", "请重新登录"));
    }

    @ExceptionHandler(WaitlistService.ForbiddenException.class)
    ResponseEntity<?> forbidden() {
        return response(error(403, "FORBIDDEN", "仅参与者可使用候补功能"));
    }

    @ExceptionHandler(WaitlistService.InvalidQueryException.class)
    ResponseEntity<?> invalidQuery(WaitlistService.InvalidQueryException ex) {
        return response(error(422, "FIELD_INVALID", "查询参数无效", ex.field(), java.util.List.of()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed(Exception ex) {
        var result = error(500, "INTERNAL_ERROR", "候补处理失败，请稍后重试");
        log.error("Waitlist request failed, traceId={}, exception={}",
                ((ApplicationResult.ErrorBody) result.body()).traceId(), ex.getClass().getName());
        return response(result);
    }

    private ResponseEntity<?> response(ApplicationResult result) {
        var builder = ResponseEntity.status(result.status()).cacheControl(CacheControl.noStore());
        if (result.status() == 429) builder.header("Retry-After", "60");
        return builder.body(result.body());
    }
}
