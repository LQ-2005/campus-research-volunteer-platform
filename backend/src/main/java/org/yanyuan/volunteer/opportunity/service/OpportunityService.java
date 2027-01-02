package org.yanyuan.volunteer.opportunity.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AccountAccess;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.OpportunityUpdateRequest;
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
    private final AuthService auth;
    private final OpportunityQueryService queries;
    private final boolean updateEnabled;
    private final Cache<UUID, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public OpportunityService(AccountAccess accounts, TemplateService templates, OpportunityRepository opportunities,
                              TemplateRepository templateRepository, ScheduleRepository schedules, AuthService auth,
                              OpportunityQueryService queries, @Value("${app.opportunity.update-enabled}") boolean updateEnabled) {
        this.accounts = accounts;
        this.templates = templates;
        this.opportunities = opportunities;
        this.templateRepository = templateRepository;
        this.schedules = schedules;
        this.auth = auth;
        this.queries = queries;
        this.updateEnabled = updateEnabled;
    }

    AccountAccess.Publisher requirePublisher(String token) {
        var actor = accounts.lockPublisher(token);
        if (!actor.canPublish()) throw new ForbiddenException(actor.accountId());
        countAttempt(actor.accountId());
        return actor;
    }

    private void countAttempt(UUID account) {
        if (attempts.get(account, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyAttemptsException();
        }
    }

    @Transactional
    public OpportunityDetail update(String token, UUID id, OpportunityUpdateRequest patch) {
        if (!updateEnabled) throw new OpportunityQueryService.NotFoundException();
        auth.current(token);
        // ADR-003：先锁活动，再锁账号并重新检查组织者资格。
        var target = opportunities.lockForUpdate(id).orElseThrow(OpportunityQueryService.NotFoundException::new);
        var actor = accounts.lockPublisher(token);
        if (!actor.canPublish() || !actor.accountId().equals(target.owner())) {
            throw new UpdateDeniedException(actor.accountId(), id);
        }
        countAttempt(actor.accountId());
        if (!"RECRUITING".equals(target.status()) || "SURVEY".equals(target.kind())) throw new ConflictException();
        var old = queries.getDetail(token, id);
        var now = opportunities.currentTime();
        if (old.startAt() == null || !old.startAt().isAfter(now)) throw new ConflictException();
        var data = patch.merge(old);
        templates.validate(data);
        var slots = validateSchedules(data.schedules());
        if (!slots.getFirst().startAt().isAfter(now)) throw new InvalidTimeException("schedules");
        if ((patch.deadline() != null && !data.deadline().isAfter(now))
                || data.deadline().isAfter(slots.getFirst().startAt())) throw new InvalidTimeException("deadline");
        if (data.capacity() < target.occupied()) throw new ConflictException();

        // 扩大披露范围时整个 PATCH 暂不生效，保持原模板和原时段。
        if (!old.disclosureFields().containsAll(data.disclosureFields())) return old.requiringReview();
        boolean narrowed = old.disclosureFields().size() > data.disclosureFields().size();
        opportunities.update(id, data);
        if (patch.schedules() != null && !slots.equals(old.schedules())) schedules.replace(id, slots);
        if (narrowed || data.candidatePoolEnabled() != old.candidatePoolEnabled()) {
            templateRepository.updateRules(id, data.candidatePoolEnabled(), data.disclosureFields(), narrowed);
        }
        return queries.getDetail(token, id);
    }

    public static class ConflictException extends RuntimeException {}

    public static class UpdateDeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;
        UpdateDeniedException(UUID actor, UUID opportunity) {
            this.actor = actor;
            this.opportunity = opportunity;
        }
        public UUID actor() { return actor; }
        public UUID opportunity() { return opportunity; }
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
