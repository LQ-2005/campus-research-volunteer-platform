package org.yanyuan.volunteer.application.service;

import java.util.List;
import org.yanyuan.volunteer.application.mapper.ApplicationRepository.ConfirmedSlot;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;

public final class ScheduleConflictPolicy {
    private ScheduleConflictPolicy() {}

    public static List<ConfirmedSlot> conflicts(List<Schedule> requested, List<ConfirmedSlot> confirmed) {
        return confirmed.stream().filter(existing -> requested.stream().anyMatch(slot ->
                slot.startAt().isBefore(existing.endAt()) && existing.startAt().isBefore(slot.endAt()))).toList();
    }
}
