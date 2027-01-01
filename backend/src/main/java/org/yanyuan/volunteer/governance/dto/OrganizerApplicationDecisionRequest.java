package org.yanyuan.volunteer.governance.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

public record OrganizerApplicationDecisionRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {"APPROVE", "REJECT"}) String decision,
        @Schema(maxLength = 500) String reason) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static OrganizerApplicationDecisionRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        return new OrganizerApplicationDecisionRequest(text(body.path("decision")), text(body.path("reason")));
    }

    private static String text(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) return null;
        if (!value.isTextual()) throw new IllegalArgumentException();
        return value.textValue();
    }

    @Override public String toString() { return "OrganizerApplicationDecisionRequest[redacted]"; }
}
