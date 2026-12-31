package org.yanyuan.volunteer.account.dto;

import java.time.Instant;
import java.util.UUID;

public record OrganizerApplication(UUID applicationId, UUID accountId, String status, String statement,
                                   String reviewConclusion, Instant submittedAt, Instant reviewedAt) {
    @Override public String toString() { return "OrganizerApplication[id=" + applicationId + "]"; }
}
