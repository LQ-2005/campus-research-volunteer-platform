package org.yanyuan.volunteer.opportunity.dto;

import java.util.List;

public record PageOfOpportunitySummaries(List<OpportunitySummary> items, int page, int size,
                                         long total, long totalPages) {}
