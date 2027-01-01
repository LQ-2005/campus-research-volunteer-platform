package org.yanyuan.volunteer.account.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

public record OrganizerApplicationCreateRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 500) String statement) {
    // 只接收申请说明，禁止 Jackson 把数字或布尔值隐式转成字符串。
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static OrganizerApplicationCreateRequest fromJson(JsonNode body) {
        JsonNode value = body.get("statement");
        if (!body.isObject() || (value != null && !value.isNull() && !value.isTextual())) {
            throw new IllegalArgumentException();
        }
        return new OrganizerApplicationCreateRequest(value == null ? null : value.textValue());
    }

    @Override public String toString() { return "OrganizerApplicationCreateRequest[redacted]"; }
}
