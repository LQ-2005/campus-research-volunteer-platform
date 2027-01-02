package org.yanyuan.volunteer.match.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** MATCH-01 推荐条目。conflict 恒有值，未冲突时空列表且 reason 为 null。 */
public record MatchItem(UUID opportunityId, String title, String type, Instant startAt, Instant endAt,
                        double matchScore, Conflict conflict) {

    public record Conflict(boolean hasConflict, List<UUID> conflictingOpportunityIds, String reason) {}
}
