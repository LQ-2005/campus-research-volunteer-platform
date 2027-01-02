package org.yanyuan.volunteer.account.service;

import java.util.List;
import java.util.UUID;

public interface AccountAccess {
    record Publisher(UUID accountId, boolean canPublish) {}

    Publisher lockPublisher(String token);
    boolean matchesAudience(UUID accountId, List<String> grades, List<String> majors);
}
