package org.yanyuan.volunteer.opportunity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(requiredProperties = {"redirectUrl", "expiresAt"})
public record SurveyRedirect(@Schema(format = "uri") String redirectUrl, Instant expiresAt) {
    @Override public String toString() { return "SurveyRedirect[redacted]"; }
}
