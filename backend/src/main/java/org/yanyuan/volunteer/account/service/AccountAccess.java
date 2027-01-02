package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.UUID;

public interface AccountAccess {
    record Publisher(UUID accountId, boolean canPublish) {}
    record Applicant(AuthService.CurrentUser user, String grade, String major, String className) {}

    Applicant lockApplicant(String token, UUID actor);
    Applicant applicant(AuthService.CurrentUser user);

    Publisher lockPublisher(String token);
    boolean matchesAudience(UUID accountId, List<String> grades, List<String> majors);
}
