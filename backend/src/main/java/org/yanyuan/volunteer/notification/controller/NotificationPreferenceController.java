package org.yanyuan.volunteer.notification.controller;

import org.springframework.beans.factory.annotation.Value;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.service.AccountService;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.notification.service.NotificationPreferenceService;

@RestController
public class NotificationPreferenceController {
    private static final Logger log = LoggerFactory.getLogger(NotificationPreferenceController.class);
    private final NotificationPreferenceService preferences;

    private final boolean enabled;

    public NotificationPreferenceController(NotificationPreferenceService preferences,
            @Value("${app.notification.preferences-enabled:false}") boolean enabled) {
        this.enabled = enabled;
        this.preferences = preferences;
    }

    @Operation(operationId = "updateNotificationPreferences", summary = "PREF-01 设置邮件通知开关", tags = "通知与偏好")
    @PutMapping("/api/v1/me/notification-preferences")
    public ResponseEntity<AccountService.NotificationPreference> updateNotificationPreferences(
            @CookieValue(name = "YY_SESSION", required = false) String token,
            @Valid @RequestBody NotificationPreferenceRequest request) {
        if (!enabled) throw new PreferencesDisabledException();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(preferences.update(token, request.mailEnabled()));
    }

    public record NotificationPreferenceRequest(
            @NotNull Boolean mailEnabled,
            @Schema(description = "仅校验格式，通知邮箱须单独验证", format = "email", nullable = true)
            @Email @Size(min = 1, max = 254) String mailAddress) {
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        static NotificationPreferenceRequest fromJson(JsonNode body) {
            JsonNode flag = body.get("mailEnabled");
            JsonNode address = body.get("mailAddress");
            if (!body.isObject() || (flag != null && !flag.isNull() && !flag.isBoolean())
                    || (address != null && !address.isNull() && !address.isTextual())) {
                throw new IllegalArgumentException();
            }
            return new NotificationPreferenceRequest(flag == null || flag.isNull() ? null : flag.booleanValue(),
                    address == null ? null : address.textValue());
        }

        @Override public String toString() { return "NotificationPreferenceRequest[redacted]"; }
    }

    private static class PreferencesDisabledException extends RuntimeException {}

    @ExceptionHandler(PreferencesDisabledException.class)
    ResponseEntity<PreferenceError> disabled() {
        return error(404, "RESOURCE_NOT_FOUND", "功能暂未开放", null);
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<PreferenceError> unauthenticated() {
        return error(401, "UNAUTHENTICATED", "请重新登录", null);
    }

    @ExceptionHandler(AccountService.EmailNotVerifiedException.class)
    ResponseEntity<PreferenceError> unverified() {
        return error(422, "EMAIL_NOT_VERIFIED", "请先验证通知邮箱", "mailEnabled");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<PreferenceError> invalid(MethodArgumentNotValidException ex) {
        return error(422, "FIELD_INVALID", "通知偏好字段无效", ex.getBindingResult().getFieldError().getField());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<PreferenceError> malformed() {
        return error(400, "INVALID_REQUEST", "请求格式错误", null);
    }

    @ExceptionHandler(NotificationPreferenceService.TooManyUpdatesException.class)
    ResponseEntity<PreferenceError> tooManyUpdates() {
        return error(429, "TOO_MANY_ATTEMPTS", "保存请求过于频繁", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<PreferenceError> unavailable(Exception ex) {
        var response = error(500, "INTERNAL_ERROR", "通知偏好保存失败，请稍后重试", null);
        log.error("PREF-01 failed, traceId={}, exception={}", response.getBody().traceId(), ex.getClass().getName());
        return response;
    }

    private ResponseEntity<PreferenceError> error(int status, String code, String message, String field) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == 429) response.header(HttpHeaders.RETRY_AFTER, "60");
        return response.body(new PreferenceError(code, message, field, UUID.randomUUID(), List.of()));
    }

    private record PreferenceError(String code, String message, String field, UUID traceId, List<?> details) {}
}
