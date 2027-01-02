package org.yanyuan.volunteer.roster.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.roster.dto.ApplicationDecisionRequest;
import org.yanyuan.volunteer.roster.dto.PageOfRosterApplications;
import org.yanyuan.volunteer.roster.service.RosterService;

@RestController
public class RosterController {
    private static final Logger log = LoggerFactory.getLogger(RosterController.class);
    private final RosterService rosters;
    private final AuditService audit;
    private final boolean enabled;

    public RosterController(RosterService rosters, AuditService audit,
                            @Value("${app.roster.enabled}") boolean enabled) {
        this.rosters = rosters;
        this.audit = audit;
        this.enabled = enabled;
    }

    @Operation(operationId = "listOpportunityApplications", summary = "LIST-01 组织者或运营者查看报名名单", tags = "名单与邀请")
    @GetMapping("/api/v1/opportunities/{opportunityId}/applications")
    public ResponseEntity<?> listApplications(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID opportunityId,
            @Parameter(schema = @Schema(allowableValues = {"PENDING", "CONFIRMED", "CANCELLED", "REJECTED",
                    "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED"}))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        if (!enabled) return missing();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(rosters.list(token, opportunityId, status, page, size));
    }

    @Operation(operationId = "decideApplication", summary = "LIST-02 组织者确认或拒绝待审核报名", tags = "名单与邀请")
    @ApiResponse(responseCode = "200", content = @Content(schema =
            @Schema(implementation = org.yanyuan.volunteer.roster.dto.ApplicationRosterItem.class)))
    @PostMapping("/api/v1/applications/{applicationId}/decision")
    public ResponseEntity<?> decideApplication(@CookieValue(name = "YY_SESSION", required = false) String token,
            @PathVariable UUID applicationId, @RequestHeader("Idempotency-Key") String requestKey,
            @RequestBody ApplicationDecisionRequest request) {
        if (!enabled) return missing();
        UUID key;
        try {
            key = UUID.fromString(requestKey);
            if (!key.toString().equalsIgnoreCase(requestKey)) return malformed();
        } catch (IllegalArgumentException ex) {
            return malformed();
        }
        return response(rosters.decide(token, applicationId, request.decision(), request.reason(), key));
    }

    private ResponseEntity<?> missing() {
        return response(ErrorBody.of("RESOURCE_NOT_FOUND", "资源不存在"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> invalidParameter(MethodArgumentTypeMismatchException ex) {
        if ("opportunityId".equals(ex.getName()) && !enabled) return missing();
        return response(ErrorBody.of("INVALID_REQUEST", "请求参数类型错误", ex.getName()));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<?> unauthenticated() {
        return response(ErrorBody.of("UNAUTHENTICATED", "请重新登录"));
    }

    @ExceptionHandler(RosterService.NotFoundException.class)
    ResponseEntity<?> notFound() {
        return response(ErrorBody.of("RESOURCE_NOT_FOUND", "活动不存在"));
    }

    @ExceptionHandler(RosterService.InvalidQueryException.class)
    ResponseEntity<?> invalidQuery(RosterService.InvalidQueryException ex) {
        return response(ErrorBody.of("FIELD_INVALID", "查询参数无效", ex.field()));
    }

    @ExceptionHandler(RosterService.DeniedException.class)
    ResponseEntity<?> denied(RosterService.DeniedException ex) {
        var result = ErrorBody.of("FORBIDDEN", "仅本活动组织者或运营者可查看报名名单");
        try {
            audit.recordRosterDenied(ex.actor(), ex.opportunity(), result.traceId());
        } catch (RuntimeException failure) {
            log.error("LIST-01 denied audit failed, traceId={}, exception={}",
                    result.traceId(), failure.getClass().getName());
        }
        return response(result);
    }

    @ExceptionHandler(RosterService.DecisionDeniedException.class)
    ResponseEntity<?> decisionDenied(RosterService.DecisionDeniedException ex) {
        var result = ApplicationResult.error(403, "FORBIDDEN", "仅本活动组织者可审核报名");
        var traceId = ((ApplicationResult.ErrorBody) result.body()).traceId();
        try {
            audit.recordDecisionDenied(ex.actor(), ex.opportunity(), ex.application(), traceId);
        } catch (RuntimeException failure) {
            log.error("LIST-02 denied audit failed, traceId={}, exception={}",
                    traceId, failure.getClass().getName());
        }
        return response(result);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestHeaderException.class})
    ResponseEntity<?> malformed() {
        return enabled ? response(ErrorBody.of("INVALID_REQUEST", "请求格式或幂等键无效")) : missing();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed(Exception ex) {
        var result = ErrorBody.of("INTERNAL_ERROR", "名单处理失败，请稍后重试");
        log.error("LIST-01 failed, traceId={}, exception={}", result.traceId(), ex.toString(), ex);
        return response(result);
    }

    private ResponseEntity<?> response(ApplicationResult result) {
        var builder = ResponseEntity.status(result.status()).cacheControl(CacheControl.noStore());
        if (result.status() == 429) builder.header(HttpHeaders.RETRY_AFTER, "60");
        return builder.body(result.body());
    }

    private record ErrorBody(String code, String message, String field, UUID traceId) {
        static ErrorBody of(String code, String message) {
            return new ErrorBody(code, message, null, UUID.randomUUID());
        }

        static ErrorBody of(String code, String message, String field) {
            return new ErrorBody(code, message, field, UUID.randomUUID());
        }
    }

    private ResponseEntity<?> response(ErrorBody body) {
        int status = switch (body.code()) {
            case "UNAUTHENTICATED" -> 401;
            case "FORBIDDEN" -> 403;
            case "RESOURCE_NOT_FOUND" -> 404;
            case "FIELD_INVALID" -> 422;
            case "INVALID_REQUEST" -> 400;
            default -> 500;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
