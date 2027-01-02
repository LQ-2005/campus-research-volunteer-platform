package org.yanyuan.volunteer.roster.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** 名单项：contact 仅含模板声明披露的字段，保留期外或未到可见阶段时缺省。 */
public record ApplicationRosterItem(UUID applicationId, UUID opportunityId, String opportunityTitle, String status,
        Instant submittedAt, Instant startAt, Instant endAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> contact, boolean contactExpired) {}
