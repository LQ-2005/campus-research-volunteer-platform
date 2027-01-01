package org.yanyuan.volunteer.account.service;

import java.util.UUID;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;

public interface QualificationAccess {
    PageOfOrganizerApplications listApplications(String status, int page, int size);
    UUID lockApplicant(UUID operator, UUID requestId);
    OrganizerApplication applyDecision(UUID requestId, UUID applicant, boolean approve);
}
