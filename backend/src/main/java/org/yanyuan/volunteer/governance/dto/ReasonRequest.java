package org.yanyuan.volunteer.governance.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

public record ReasonRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 500) String reason) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static ReasonRequest fromJson(JsonNode body) {
        var reason = body.path("reason");
        if (!reason.isTextual()) throw new IllegalArgumentException();
        String text = reason.textValue();
        if (text.isBlank() || text.indexOf(0) >= 0 || text.codePointCount(0, text.length()) > 500) {
            throw new IllegalArgumentException();
        }
        return new ReasonRequest(text.strip());
    }

    @Override public String toString() { return "ReasonRequest[redacted]"; }
}
