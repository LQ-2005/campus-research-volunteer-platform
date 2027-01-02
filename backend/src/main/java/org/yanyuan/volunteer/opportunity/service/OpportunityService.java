package org.yanyuan.volunteer.opportunity.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;
import org.yanyuan.volunteer.opportunity.mapper.ScheduleRepository;
import org.yanyuan.volunteer.opportunity.mapper.TemplateRepository;
import org.yanyuan.volunteer.opportunity.service.TemplateService.InvalidFieldException;

@Service
public class OpportunityService {
    private final AccountAccess accounts;
    private final TemplateService templates;
    private final OpportunityRepository opportunities;
    private final TemplateRepository templateRepository;
    private final ScheduleRepository schedules;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OpportunityService(AccountAccess accounts, TemplateService templates, OpportunityRepository opportunities,
                              TemplateRepository templateRepository, ScheduleRepository schedules) {
        this.accounts = accounts;
        this.templates = templates;
        this.opportunities = opportunities;
        this.templateRepository = templateRepository;
        this.schedules = schedules;
    }

    AccountAccess.Publisher requirePublisher(String token) {
        var actor = accounts.lockPublisher(token);
        if (!actor.canPublish()) throw new ForbiddenException(actor.accountId());
        countAttempt(actor.accountId());
        return actor;
    }

    void countAttempt(UUID account) {
        if (attempts.get(account, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
    }

    @Transactional
    public OpportunityDetail publish(String token, OpportunityCreateRequest request) {
        var actor = requirePublisher(token);
        var template = templates.validate(request);
        var slots = validateSchedules(request.schedules());
        var first = slots.getFirst();
        if (!request.deadline().isAfter(opportunities.currentTime()) || request.deadline().isAfter(first.startAt())) {
            throw new InvalidTimeException("deadline");
        }
        UUID id = UUID.randomUUID();
        opportunities.save(id, actor.accountId(), request);
        templateRepository.save(id, template, request);
        schedules.saveAll(id, slots);
        return new OpportunityDetail(id, request.title().strip(), request.type(), "RECRUITING",
                first.startAt(), slots.getLast().endAt(), first.location(), request.capacity(), request.capacity(),
                request.applicationMode(), request.candidatePoolEnabled(), request.deadline(), request.description().strip(),
                slots, request.eligibilityRequirements(), request.itemRequirements(), request.disclosureFields(),
                request.consentNotice(), request.dataUsage(), request.confidentiality(), false, 1, false, false, null);
    }

    private List<Schedule> validateSchedules(List<Schedule> input) {
        var slots = new ArrayList<Schedule>();
        for (int i = 0; i < input.size(); i++) {
            var slot = input.get(i);
            String field = "schedules[" + i + "]";
            if (slot.startAt() == null) throw new InvalidFieldException(field + ".startAt");
            if (slot.endAt() == null) throw new InvalidFieldException(field + ".endAt");
            if (!slot.startAt().isBefore(slot.endAt())) throw new InvalidTimeException(field + ".endAt");
            if (slot.location() != null && slot.location().indexOf(0) >= 0) {
                throw new InvalidFieldException(field + ".location");
            }
            long minutes = Duration.between(slot.startAt(), slot.endAt()).toMinutes();
            if (minutes > Integer.MAX_VALUE) throw new InvalidTimeException(field + ".endAt");
            slots.add(new Schedule(slot.startAt(), slot.endAt(), slot.location(), (int) minutes));
        }
        slots.sort(Comparator.comparing(Schedule::startAt));
        for (int i = 1; i < slots.size(); i++) {
            if (slots.get(i).startAt().isBefore(slots.get(i - 1).endAt())) throw new InvalidTimeException("schedules");
        }
        return slots;
    }

    public static class ForbiddenException extends RuntimeException {
        private final UUID actor;
        ForbiddenException(UUID actor) { this.actor = actor; }
        public UUID actor() { return actor; }
    }

    public static class InvalidTimeException extends RuntimeException {
        private final String field;
        InvalidTimeException(String field) { this.field = field; }
        public String field() { return field; }
    }

    public static class TooManyAttemptsException extends RuntimeException {}
}
