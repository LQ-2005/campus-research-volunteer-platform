package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.UUID;

public interface AccountAccess {
    record Publisher(UUID accountId, boolean canPublish) {}
    record Applicant(AuthService.CurrentUser user, String grade, String major, String className) {}

    Applicant lockApplicant(String token, UUID actor);
    Applicant applicant(AuthService.CurrentUser user);

    /** 仅按账号 ID 加行锁用于跨活动复核串行化，不校验会话归属或状态。 */
    void lockParticipant(UUID accountId);

    Publisher lockPublisher(String token);
    boolean matchesAudience(UUID accountId, List<String> grades, List<String> majors);
}
