package org.yanyuan.volunteer.opportunity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

public record OpportunitySummary(UUID opportunityId, String title, String type, String status,
                                 Instant startAt, Instant endAt, String location, Integer capacity,
                                 Integer remainingSeats,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) String applicationMode,
                                 boolean candidatePoolEnabled) {}
