package org.yanyuan.volunteer.opportunity.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;

public record OpportunityDetail(
        UUID opportunityId, String title, String type, String status, Instant startAt, Instant endAt, String location,
        int capacity, int remainingSeats, String applicationMode, boolean candidatePoolEnabled,
        Instant deadline, String description, List<Schedule> schedules, String eligibilityRequirements,
        String itemRequirements, List<String> disclosureFields, String consentNotice, String dataUsage,
        String confidentiality, boolean surveyEntry, int templateVersion, boolean viewerCanApply,
        boolean reviewRequired, String rejectionReason) {
    @Override public String toString() { return "OpportunityDetail[id=" + opportunityId + "]"; }
}
