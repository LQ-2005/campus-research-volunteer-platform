package org.yanyuan.volunteer.opportunity.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.SurveyCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.SurveyRedirect;
import org.yanyuan.volunteer.opportunity.mapper.OpportunityRepository;
import org.yanyuan.volunteer.opportunity.mapper.SurveyEntryRepository;
import org.yanyuan.volunteer.opportunity.mapper.TemplateRepository;
import org.yanyuan.volunteer.opportunity.service.TemplateService.InvalidFieldException;

@Service
public class SurveyService {
    private final OpportunityService publishing;
    private final OpportunityQueryService queries;
    private final TemplateService templates;
    private final OpportunityRepository opportunities;
    private final TemplateRepository snapshots;
    private final SurveyEntryRepository entries;
    private final AuthService auth;
    private final SurveyEntryVisibility visibility;

    public SurveyService(OpportunityService publishing, OpportunityQueryService queries, TemplateService templates,
                         OpportunityRepository opportunities, TemplateRepository snapshots, SurveyEntryRepository entries,
                         AuthService auth, SurveyEntryVisibility visibility) {
        this.publishing = publishing;
        this.queries = queries;
        this.templates = templates;
        this.opportunities = opportunities;
        this.snapshots = snapshots;
        this.entries = entries;
        this.auth = auth;
        this.visibility = visibility;
    }

    // 每次跳转使用新的数据库快照，不依赖详情页先前返回的可见性。
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SurveyRedirect resolveRedirect(String token, UUID opportunityId) {
        var viewer = auth.current(token);
        var survey = opportunities.findById(opportunityId)
                .filter(row -> "SURVEY".equals(row.kind()))
                .orElseThrow(OpportunityQueryService.NotFoundException::new);
        if (!SurveyEntryVisibility.eligibleRole(viewer.roles())) {
            throw new RedirectDeniedException(viewer.accountId(), opportunityId);
        }
        if ("ENDED".equals(survey.status()) || "WITHDRAWN".equals(survey.status())) throw new ClosedException();
        var entry = entries.findByOpportunity(opportunityId).orElseThrow(OpportunityQueryService.NotFoundException::new);
        if (!visibility.matchesAudience(viewer.accountId(), entry.audience())) {
            throw new RedirectDeniedException(viewer.accountId(), opportunityId);
        }
        if (!survey.deadline().isAfter(opportunities.currentTime())) throw new ClosedException();
        if (!SurveyEntryVisibility.validUrl(entry.url())) throw new InvalidLinkException();
        return new SurveyRedirect(entry.url(), survey.deadline());
    }

    public static class ClosedException extends RuntimeException {}

    public static class RedirectDeniedException extends RuntimeException {
        private final UUID actor;
        private final UUID opportunity;

        RedirectDeniedException(UUID actor, UUID opportunity) {
            this.actor = actor;
            this.opportunity = opportunity;
        }

        public UUID actor() { return actor; }
        public UUID opportunity() { return opportunity; }
    }

    @Transactional
    public OpportunityDetail publish(String token, SurveyCreateRequest request) {
        var actor = publishing.requirePublisher(token);
        TemplateService.checkText(request.title(), "title", true, 120);
        TemplateService.checkText(request.description(), "description", false, Integer.MAX_VALUE);
        TemplateService.checkText(request.surveyUrl(), "surveyUrl", true, 2048);
        if (!SurveyEntryVisibility.validUrl(request.surveyUrl())) throw new InvalidLinkException();
        if (request.deadline() == null || !request.deadline().isAfter(opportunities.currentTime())) {
            throw new InvalidFieldException("deadline");
        }
        try {
            var target = SurveyEntryVisibility.parseAudience(request.audience());
            if (target.grades().isEmpty() && target.majors().isEmpty() && !request.confirmAllAudience()) {
                throw new InvalidFieldException("confirmAllAudience");
            }
        } catch (IllegalArgumentException ex) {
            throw new InvalidFieldException("audience");
        }

        UUID id = UUID.randomUUID();
        opportunities.saveSurvey(id, actor.accountId(), request.title().strip(),
                request.description() == null ? "" : request.description().strip(), request.deadline());
        snapshots.saveSurvey(id, templates.getTemplate(token, "SURVEY"));
        entries.save(id, request.surveyUrl(), request.audience().toString());
        return queries.getDetail(token, id);
    }

    public static class InvalidLinkException extends RuntimeException {}
}
