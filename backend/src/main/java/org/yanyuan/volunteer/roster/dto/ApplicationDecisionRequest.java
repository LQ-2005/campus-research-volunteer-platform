package org.yanyuan.volunteer.roster.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** LIST-02 请求体：decision 必填 CONFIRM|REJECT，reason 可选、最长 500 字。 */
public record ApplicationDecisionRequest(String decision, String reason) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static ApplicationDecisionRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        var decision = body.path("decision");
        var reason = body.path("reason");
        return new ApplicationDecisionRequest(
                decision.isTextual() ? decision.textValue() : null,
                reason.isTextual() ? reason.textValue() : null);
    }

    @Override public String toString() { return "ApplicationDecisionRequest[redacted]"; }
}
