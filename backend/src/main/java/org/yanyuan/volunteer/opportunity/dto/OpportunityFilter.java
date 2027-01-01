package org.yanyuan.volunteer.opportunity.dto;

import java.time.Instant;

public record OpportunityFilter(String type, String keyword, Instant timeFrom, Instant timeTo, int page, int size) {}
