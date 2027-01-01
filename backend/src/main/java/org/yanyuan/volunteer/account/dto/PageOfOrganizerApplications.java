package org.yanyuan.volunteer.account.dto;

import java.util.List;

public record PageOfOrganizerApplications(List<OrganizerApplication> items, int page, int size,
                                           long total, long totalPages) {}
