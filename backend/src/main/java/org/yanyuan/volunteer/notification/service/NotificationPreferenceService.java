package org.yanyuan.volunteer.notification.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.yanyuan.volunteer.account.service.AccountService;
import org.yanyuan.volunteer.account.service.AuthService;

@Service
public class NotificationPreferenceService {
    private final AuthService auth;
    private final AccountService accounts;
    private final Cache<UUID, AtomicInteger> updates = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public NotificationPreferenceService(AuthService auth, AccountService accounts) {
        this.auth = auth;
        this.accounts = accounts;
    }

    public AccountService.NotificationPreference update(String token, boolean enabled) {
        UUID id = auth.current(token).accountId();
        if (updates.get(id, key -> new AtomicInteger()).incrementAndGet() > 60) {
            throw new TooManyUpdatesException();
        }
        return accounts.updateNotificationPreferences(id, enabled);
    }

    public static class TooManyUpdatesException extends RuntimeException {}
}
