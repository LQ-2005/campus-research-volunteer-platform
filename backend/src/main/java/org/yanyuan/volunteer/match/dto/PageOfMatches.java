package org.yanyuan.volunteer.match.dto;

import java.util.List;

/** MATCH-01 推荐分页。档案不完整时 profileRequired=true 且 items 为空。 */
public record PageOfMatches(List<MatchItem> items, int page, int size, long total, long totalPages,
                            boolean profileRequired) {}
