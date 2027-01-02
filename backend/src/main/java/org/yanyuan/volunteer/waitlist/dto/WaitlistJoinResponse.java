package org.yanyuan.volunteer.waitlist.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** WL-01 入队响应，对应 openapi 的 WaitlistEntry；promotionDeadline 仅在审核补位进入待审时有值。 */
@Schema(description = "候补记录")
public record WaitlistJoinResponse(UUID waitlistId, UUID opportunityId, String opportunityTitle, int position,
                                   String status, Instant joinedAt, Instant promotionDeadline) {}
