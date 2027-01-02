package org.yanyuan.volunteer.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApplicationCancelResponse(UUID applicationId, String status, int remainingSeats,
                                        Object promotedWaitlistEntry) {}
