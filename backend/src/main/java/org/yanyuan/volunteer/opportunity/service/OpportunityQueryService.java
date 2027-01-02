package org.yanyuan.volunteer.opportunity.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.service.ApplicationService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest.Schedule;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.OpportunityFilter;
import org.yanyuan.volunteer.opportunity.dto.PageOfOpportunitySummaries;
import org.yanyuan.volunteer.opportunity.dto.Template.OpportunityType;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;
import org.yanyuan.volunteer.opportunity.mapper.ScheduleRepository;
import org.yanyuan.volunteer.opportunity.mapper.TemplateRepository;

@Service
public class OpportunityQueryService {
    private static final Pattern TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}[Tt][0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]+)?([Zz]|[+-][0-9]{2}:[0-9]{2})");
    private final AuthService auth;
    private final OpportunityRepository opportunities;
    private final ScheduleRepository schedules;
    private final TemplateRepository templates;
    private final SurveyEntryVisibility surveys;
    private final ApplicationService applications;
    private final boolean applicationsEnabled;

    public OpportunityQueryService(AuthService auth, OpportunityRepository opportunities,
                                   ScheduleRepository schedules, TemplateRepository templates,
                                   SurveyEntryVisibility surveys, ApplicationService applications,
                                   @Value("${app.application.enabled}") boolean applicationsEnabled) {
        this.applications = applications;
        this.applicationsEnabled = applicationsEnabled;
        this.auth = auth;
        this.opportunities = opportunities;
        this.schedules = schedules;
        this.templates = templates;
        this.surveys = surveys;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OpportunityDetail getDetail(String token, UUID id) {
        var viewer = auth.current(token);
        var activity = opportunities.findById(id).orElseThrow(NotFoundException::new);
        var template = templates.findByOpportunity(id);
        if ("WITHDRAWN".equals(activity.status())) {
            return OpportunityDetail.withdrawn(id, activity.deadline(), template.version());
        }
        boolean survey = "SURVEY".equals(activity.kind());
        boolean surveyEntry = survey && !"ENDED".equals(activity.status())
                && SurveyEntryVisibility.eligibleRole(viewer.roles())
                && activity.deadline().isAfter(opportunities.currentTime())
                && surveys.visible(id, viewer.accountId());
        List<Schedule> slots = survey ? List.of() : schedules.findByOpportunity(id);
        var first = slots.isEmpty() ? null : slots.getFirst();
        var end = slots.stream().map(Schedule::endAt).max(Instant::compareTo).orElse(null);
        boolean canApply = applicationsEnabled && !survey && first != null && activity.remaining() > 0
                && "RECRUITING".equals(activity.status()) && activity.deadline().isAfter(opportunities.currentTime())
                && first.startAt().isAfter(opportunities.currentTime())
                && applications.canApply(viewer, id, activity.eligibility(), slots);
        return new OpportunityDetail(id, activity.title(), activity.kind(), activity.status(),
                first == null ? null : first.startAt(), end, first == null ? null : first.location(),
                activity.capacity(), activity.remaining(), activity.mode(), template.candidatePool(),
                activity.deadline(), activity.description(), slots, activity.eligibility(), activity.materials(),
                survey ? List.of() : template.disclosureFields(), template.consentNotice(), template.dataUsage(),
                template.confidentiality(), surveyEntry, template.version(), canApply, false, null);
    }

    public static class NotFoundException extends RuntimeException {}

    // 计数与分页共享数据库快照，避免并发发布时总数和当前页不一致。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageOfOpportunitySummaries search(String token, String type, String keyword, String timeFrom,
                                             String timeTo, int page, int size) {
        auth.current(token);
        if (page < 1) throw new InvalidFilterException("page");
        if (size < 1 || size > 20) throw new InvalidFilterException("size");
        if (type != null) {
            try {
                OpportunityType.valueOf(type);
            } catch (IllegalArgumentException ex) {
                throw new InvalidFilterException("type");
            }
        }
        if (keyword != null && keyword.indexOf(0) >= 0) throw new InvalidFilterException("keyword");
        Instant from = parseTime(timeFrom, "timeFrom");
        Instant to = parseTime(timeTo, "timeTo");
        if (from != null && to != null && from.isAfter(to)) throw new InvalidRangeException();
        var filter = new OpportunityFilter(type, keyword == null ? "" : keyword.strip(), from, to, page, size);
        return opportunities.search(filter);
    }

    private static Instant parseTime(String value, String field) {
        if (value == null) return null;
        if (!TIMESTAMP.matcher(value).matches()) throw new InvalidFilterException(field);
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ex) {
            throw new InvalidFilterException(field);
        }
    }

    public static class InvalidFilterException extends RuntimeException {
        private final String field;
        InvalidFilterException(String field) { this.field = field; }
        public String field() { return field; }
    }

    public static class InvalidRangeException extends RuntimeException {}
}
