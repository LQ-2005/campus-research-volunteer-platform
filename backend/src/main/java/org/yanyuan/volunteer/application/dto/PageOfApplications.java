package org.yanyuan.volunteer.application.dto;

import java.util.List;

public record PageOfApplications(List<ApplicationSummary> items, int page, int size, long total, long totalPages) {}
