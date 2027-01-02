package org.yanyuan.volunteer.waitlist.dto;

import java.util.List;

/** WL-03 本人候补分页列表，对应 openapi 的 PageOfWaitlistEntries。 */
public record PageOfWaitlist(List<WaitlistJoinResponse> items, int page, int size, long total, long totalPages) {}
