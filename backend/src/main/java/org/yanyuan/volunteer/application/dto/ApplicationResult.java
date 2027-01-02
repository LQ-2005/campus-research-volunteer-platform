package org.yanyuan.volunteer.application.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ApplicationResult(int status, Object body) {
    public record ApplicationCreateResponse(UUID applicationId, String status, int remainingSeats, boolean waitlistAvailable) {}
    public record ErrorBody(String code, String message, String field, UUID traceId, List<?> details) {}

    public static ApplicationResult error(int status, String code, String message) {
        return error(status, code, message, null, List.of());
    }

    public static ApplicationResult invalid(String field) {
        return error(422, "FIELD_INVALID", "请检查报名信息", field,
                List.of(Map.of("field", field, "message", "字段缺失或无效")));
    }

    public static ApplicationResult error(int status, String code, String message, String field, List<?> details) {
        return new ApplicationResult(status, new ErrorBody(code, message, field, UUID.randomUUID(), details));
    }
}
