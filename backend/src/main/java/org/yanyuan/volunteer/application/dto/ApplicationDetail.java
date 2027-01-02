package org.yanyuan.volunteer.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ApplicationDetail(
        UUID applicationId,
        UUID opportunityId,
        String opportunityTitle,
        String status,
        Instant submittedAt,
        Instant startAt,
        Instant endAt,
        Contact contact,
        boolean contactExpired,
        Conflict conflict) {
    public record Contact(
            @JsonInclude(JsonInclude.Include.NON_NULL) String name,
            @JsonInclude(JsonInclude.Include.NON_NULL) String phone) {}

    public record Conflict(boolean hasConflict, List<UUID> conflictingOpportunityIds, String reason) {}

    @Override
    public String toString() {
        return "ApplicationDetail[applicationId=" + applicationId + "]";
    }
}
