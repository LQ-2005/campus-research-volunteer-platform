package org.yanyuan.volunteer.opportunity.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.opportunity.dto.OpportunityDetail;
import org.yanyuan.volunteer.opportunity.dto.SurveyCreateRequest;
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

    public SurveyService(OpportunityService publishing, OpportunityQueryService queries, TemplateService templates,
                         OpportunityRepository opportunities, TemplateRepository snapshots, SurveyEntryRepository entries) {
        this.publishing = publishing;
        this.queries = queries;
        this.templates = templates;
        this.opportunities = opportunities;
        this.snapshots = snapshots;
        this.entries = entries;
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
