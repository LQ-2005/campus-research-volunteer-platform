package org.yanyuan.volunteer.account.service;

import java.util.UUID;

public interface AccountAccess {
    record Publisher(UUID accountId, boolean canPublish) {}

    Publisher lockPublisher(String token);
}
