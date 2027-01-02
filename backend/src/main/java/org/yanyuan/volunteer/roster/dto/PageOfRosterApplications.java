package org.yanyuan.volunteer.roster.dto;

import java.util.List;

public record PageOfRosterApplications(List<ApplicationRosterItem> items, int page, int size, long total,
                                       long totalPages) {}
