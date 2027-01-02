package org.yanyuan.volunteer.application.dto;

import java.time.Instant;
import java.util.UUID;

public record ApplicationSummary(UUID applicationId, UUID opportunityId, String opportunityTitle, String status,
                                 Instant submittedAt, Instant startAt, Instant endAt) {}
