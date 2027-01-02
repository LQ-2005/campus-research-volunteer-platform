package org.yanyuan.volunteer.opportunity.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;

public record OpportunityUpdateRequest(
        String title, String description, Instant deadline, List<Schedule> schedules, Integer capacity,
        String eligibilityRequirements, String itemRequirements, List<String> disclosureFields,
        Boolean candidatePoolEnabled, String applicationMode) {
    private static final Set<String> FIELDS = Set.of("title", "description", "deadline", "schedules", "capacity",
            "eligibilityRequirements", "itemRequirements", "disclosureFields", "candidatePoolEnabled", "applicationMode");

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static OpportunityUpdateRequest fromJson(JsonNode body) {
        if (!body.isObject() || body.isEmpty()) throw new IllegalArgumentException();
        body.fields().forEachRemaining(field -> {
            if (!FIELDS.contains(field.getKey()) || field.getValue().isNull()) throw new IllegalArgumentException();
        });
        var input = OpportunityCreateRequest.fromJson(body);
        if (body.has("deadline") && input.deadline() == null) throw new IllegalArgumentException();
        return new OpportunityUpdateRequest(input.title(), input.description(), input.deadline(),
                body.has("schedules") ? input.schedules() : null, input.capacity(),
                input.eligibilityRequirements(), input.itemRequirements(),
                body.has("disclosureFields") ? input.disclosureFields() : null,
                body.has("candidatePoolEnabled") ? input.candidatePoolEnabled() : null, input.applicationMode());
    }

    public OpportunityCreateRequest merge(OpportunityDetail old) {
        return new OpportunityCreateRequest(old.type(), title == null ? old.title() : title,
                description == null ? old.description() : description, deadline == null ? old.deadline() : deadline,
                schedules == null ? old.schedules() : schedules, capacity == null ? old.capacity() : capacity,
                eligibilityRequirements == null ? old.eligibilityRequirements() : eligibilityRequirements,
                itemRequirements == null ? old.itemRequirements() : itemRequirements,
                disclosureFields == null ? old.disclosureFields() : disclosureFields,
                old.consentNotice(), old.dataUsage(), old.confidentiality(),
                candidatePoolEnabled == null ? old.candidatePoolEnabled() : candidatePoolEnabled,
                applicationMode == null ? old.applicationMode() : applicationMode);
    }

    @Override public String toString() { return "OpportunityUpdateRequest[redacted]"; }
}
