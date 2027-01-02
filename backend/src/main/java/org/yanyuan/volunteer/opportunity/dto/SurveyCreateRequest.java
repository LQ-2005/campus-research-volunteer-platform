package org.yanyuan.volunteer.opportunity.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

@Schema(requiredProperties = {"title", "deadline", "surveyUrl", "audience"})
public record SurveyCreateRequest(
        @Schema(maxLength = 120) String title, String description, Instant deadline,
        @Schema(format = "uri", maxLength = 2048) String surveyUrl,
        @Schema(implementation = SurveyAudience.class) JsonNode audience, boolean confirmAllAudience) {
    public record SurveyAudience(List<String> grades, List<String> majors) {}

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static SurveyCreateRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        var confirm = body.get("confirmAllAudience");
        if (confirm != null && !confirm.isBoolean()) throw new IllegalArgumentException();
        return new SurveyCreateRequest(OpportunityCreateRequest.text(body, "title"),
                OpportunityCreateRequest.text(body, "description"), OpportunityCreateRequest.time(body, "deadline"),
                OpportunityCreateRequest.text(body, "surveyUrl"), body.get("audience"),
                confirm != null && confirm.booleanValue());
    }

    @Override public String toString() { return "SurveyCreateRequest[redacted]"; }
}
