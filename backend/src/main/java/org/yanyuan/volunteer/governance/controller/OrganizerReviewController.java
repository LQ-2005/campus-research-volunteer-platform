package org.yanyuan.volunteer.governance.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.governance.service.OrganizerReviewService;

@RestController
public class OrganizerReviewController {
    private static final Logger log = LoggerFactory.getLogger(OrganizerReviewController.class);
    private final OrganizerReviewService reviews;

    public OrganizerReviewController(OrganizerReviewService reviews) {
        this.reviews = reviews;
    }

    @Operation(operationId = "listOrganizerApplications", summary = "ROLE-03 查看组织者资格申请（运营者）", tags = "组织者资格")
    @GetMapping("/api/v1/admin/organizer-applications")
    public ResponseEntity<PageOfOrganizerApplications> listOrganizerApplications(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(allowableValues = {"PENDING", "APPROVED", "REJECTED"}))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.list(token, status, page, size));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ReviewError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(OrganizerReviewService.ForbiddenException.class)
    ResponseEntity<ReviewError> forbidden() {
        return error(403, "FORBIDDEN", "仅运营者可查看组织者资格申请列表", null);
    }

    @ExceptionHandler(OrganizerReviewService.InvalidQueryException.class)
    ResponseEntity<ReviewError> invalidQuery(OrganizerReviewService.InvalidQueryException ex) {
        return error(422, "FIELD_INVALID", "申请状态或分页参数无效", ex.field());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ReviewError> malformed(MethodArgumentTypeMismatchException ex) {
        return error(400, "INVALID_REQUEST", "分页参数必须为整数", ex.getName());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ReviewError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "申请列表查询失败，请稍后重试", null);
        log.error("ROLE-03 failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<ReviewError> error(int status, String code, String message, String field) {
        UUID traceId = UUID.randomUUID();
        if (status == 403) log.warn("ROLE-03 forbidden, traceId={}", traceId);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ReviewError(code, message, field, traceId, List.of()));
    }

    private record ReviewError(String code, String message, String field, UUID traceId, List<?> details) {}
}
