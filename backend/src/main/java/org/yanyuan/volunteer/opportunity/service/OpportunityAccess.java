package org.yanyuan.volunteer.opportunity.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;
import org.yanyuan.volunteer.opportunity.mapper.ScheduleRepository;
import org.yanyuan.volunteer.opportunity.mapper.TemplateRepository;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OpportunityAccess {
    private final OpportunityRepository activities;
    private final TemplateRepository templates;
    private final ScheduleRepository schedules;

    public OpportunityAccess(OpportunityRepository activities, TemplateRepository templates, ScheduleRepository schedules) {
        this.activities = activities;
        this.templates = templates;
        this.schedules = schedules;
    }

    public record Rule(String code, boolean required, String type) {}
    public record Snapshot(UUID id, String status, Instant deadline, String mode, Integer remaining,
                           String eligibility, int version, List<String> disclosure, List<Rule> rules,
                           List<Schedule> slots) {
        public boolean open(Instant now) {
            return "RECRUITING".equals(status) && mode != null && deadline.isAfter(now)
                    && !slots.isEmpty() && slots.getFirst().startAt().isAfter(now);
        }
    }

    public Optional<Snapshot> lockSnapshot(UUID id) {
        if (activities.lockOwner(id).isEmpty()) return Optional.empty();
        return activities.findById(id).map(row -> {
            var template = templates.findByOpportunity(id);
            var rules = templates.applicationRules(id).stream()
                    .map(r -> new Rule(r.code(), r.required(), r.type())).toList();
            return new Snapshot(id, row.status(), row.deadline(), row.mode(), row.remaining(), row.eligibility(),
                    template.version(), template.disclosureFields(), rules, schedules.findByOpportunity(id));
        });
    }

    public Instant now() { return activities.currentTime(); }

    public List<String> disclosureFields(UUID opportunityId) {
        return templates.findByOpportunity(opportunityId).disclosureFields();
    }
}
