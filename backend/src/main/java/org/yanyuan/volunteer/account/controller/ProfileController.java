package org.yanyuan.volunteer.account.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.yanyuan.volunteer.audit.service.AuditService;
import java.util.List;
import java.util.UUID;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.yanyuan.volunteer.account.dto.ProfileUpdateRequest;
import org.yanyuan.volunteer.account.service.InvalidProfileException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.dto.Profile;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.ProfileService;

@RestController
public class ProfileController {
    private static final Logger log = LoggerFactory.getLogger(ProfileController.class);
    private final ProfileService profiles;

    private final AuditService audit;

    public ProfileController(ProfileService profiles, AuditService audit) {
        this.audit = audit;
        this.profiles = profiles;
    }

    @Operation(operationId = "getMyProfile", summary = "PROF-01 读取个人档案", tags = "档案与偏好")
    @GetMapping("/api/v1/me/profile")
    public ResponseEntity<Profile> getMyProfile(@CookieValue(name = "YY_SESSION", required = false) String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profiles.getProfile(token));
    }

    @Operation(operationId = "updateMyProfile", summary = "PROF-02 保存个人档案", tags = "档案与偏好")
    @PutMapping("/api/v1/me/profile")
    public ResponseEntity<Profile> updateMyProfile(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @RequestBody ProfileUpdateRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profiles.updateProfile(token, request));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProfileError> malformed() {
        return error(400, "INVALID_REQUEST", "请求格式错误");
    }

    @ExceptionHandler(InvalidProfileException.class)
    ResponseEntity<ProfileError> invalid(InvalidProfileException ex) {
        return ResponseEntity.unprocessableEntity().cacheControl(CacheControl.noStore())
                .body(new ProfileError(ex.code(), ex.getMessage(), ex.field(), UUID.randomUUID(), List.of()));
    }

    @ExceptionHandler(ProfileService.TooManyUpdatesException.class)
    ResponseEntity<ProfileError> tooManyUpdates() {
        return ResponseEntity.status(429).cacheControl(CacheControl.noStore()).header(HttpHeaders.RETRY_AFTER, "60")
                .body(new ProfileError("TOO_MANY_ATTEMPTS", "保存请求过于频繁", null, UUID.randomUUID(), List.of()));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<ProfileError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录");
    }

    @ExceptionHandler(ProfileService.ForbiddenException.class)
    ResponseEntity<ProfileError> forbidden(ProfileService.ForbiddenException ex, HttpServletRequest request) {
        var response = error(403, "FORBIDDEN", "当前账号无权访问参与者档案");
        audit.recordAccessDenied(ex.actor, "PUT".equals(request.getMethod()) ? "PROF-02" : "PROF-01", response.getBody().traceId());
        return response;
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProfileError> unavailable() {
        return error(500, "INTERNAL_ERROR", "档案操作失败，请稍后重试");
    }

    private ResponseEntity<ProfileError> error(int status, String code, String message) {
        UUID traceId = UUID.randomUUID();
        if (status == 403 || status == 500) log.warn("Profile request failed, code={}, traceId={}", code, traceId);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ProfileError(code, message, null, traceId, List.of()));
    }

    private record ProfileError(String code, String message, String field, UUID traceId, List<?> details) {}
}
