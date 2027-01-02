package org.yanyuan.volunteer.opportunity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;

public record OpportunityDetail(
        UUID opportunityId, @JsonInclude(JsonInclude.Include.NON_NULL) String title,
        @JsonInclude(JsonInclude.Include.NON_NULL) String type, String status, Instant startAt, Instant endAt, String location,
        Integer capacity, Integer remainingSeats, @JsonInclude(JsonInclude.Include.NON_NULL) String applicationMode,
        boolean candidatePoolEnabled,
        Instant deadline, @JsonInclude(JsonInclude.Include.NON_NULL) String description,
        List<Schedule> schedules, String eligibilityRequirements,
        String itemRequirements, List<String> disclosureFields, String consentNotice, String dataUsage,
        String confidentiality, boolean surveyEntry, int templateVersion, boolean viewerCanApply,
        boolean reviewRequired, String rejectionReason) {
    public OpportunityDetail requiringReview() {
        return new OpportunityDetail(opportunityId, title, type, status, startAt, endAt, location, capacity,
                remainingSeats, applicationMode, candidatePoolEnabled, deadline, description, schedules,
                eligibilityRequirements, itemRequirements, disclosureFields, consentNotice, dataUsage,
                confidentiality, surveyEntry, templateVersion, viewerCanApply, true, rejectionReason);
    }

    public static OpportunityDetail withdrawn(UUID id, Instant deadline, int version) {
        return new OpportunityDetail(id, null, null, "WITHDRAWN", null, null, null,
                null, null, null, false, deadline, null, List.of(), null, null,
                List.of(), null, null, null, false, version, false, false, null);
    }

    @Override public String toString() { return "OpportunityDetail[id=" + opportunityId + "]"; }
}
