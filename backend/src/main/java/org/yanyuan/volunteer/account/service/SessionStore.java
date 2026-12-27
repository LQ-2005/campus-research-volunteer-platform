package org.yanyuan.volunteer.account.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

@Component
public class SessionStore {
    private static final Duration SESSION_LIFETIME = Duration.ofHours(12);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Cache<String, Session> sessions = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(SESSION_LIFETIME)
            .build();

    public IssuedSession issue(UUID accountId, List<String> roles, String accountStatus) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(SESSION_LIFETIME);
        sessions.put(token, new Session(accountId, roles, accountStatus, expiresAt));
        return new IssuedSession(token, expiresAt);
    }

    /** 原子移除指定会话；缺失、过期或已撤销时返回 false。 */
    public boolean revoke(String token) {
        return token != null && sessions.asMap().remove(token) != null;
    }

    public record IssuedSession(String token, Instant expiresAt) {}

    public record Session(UUID accountId, List<String> roles, String accountStatus, Instant expiresAt) {}
}
