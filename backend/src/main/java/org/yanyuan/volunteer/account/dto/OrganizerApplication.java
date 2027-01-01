package org.yanyuan.volunteer.account.dto;

import java.time.Instant;
import java.util.UUID;

public record OrganizerApplication(UUID applicationId, UUID accountId, String status, String statement,
                                   String reviewConclusion, Instant submittedAt, Instant reviewedAt) {
    public OrganizerApplication withConclusion(String conclusion) {
        return new OrganizerApplication(applicationId, accountId, status, statement, conclusion, submittedAt, reviewedAt);
    }

    @Override public String toString() { return "OrganizerApplication[id=" + applicationId + "]"; }
}
