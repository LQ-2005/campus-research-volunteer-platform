package org.yanyuan.volunteer.account.service;

import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;

public interface QualificationAccess {
    PageOfOrganizerApplications listApplications(String status, int page, int size);
}
