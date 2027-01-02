package org.yanyuan.volunteer.roster.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.audit.service.AuditService;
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

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed(Exception ex) {
        var result = ErrorBody.of("INTERNAL_ERROR", "名单查询失败，请稍后重试");
        log.error("LIST-01 failed, traceId={}, exception={}", result.traceId(), ex.toString(), ex);
        return response(result);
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
