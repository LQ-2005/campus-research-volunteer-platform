package org.yanyuan.volunteer.account.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class GitHubOAuthService {
    private static final String PENDING = GitHubOAuthService.class.getName() + ".pending";
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final boolean enabled;
    private final String clientId;
    private final String redirectUri;
    private final Clock clock;

    @Autowired
    public GitHubOAuthService(@Value("${app.oauth.github.enabled:false}") boolean enabled,
                              @Value("${app.oauth.github.client-id:}") String clientId,
                              @Value("${app.oauth.github.redirect-uri:}") String redirectUri) {
        this(enabled, clientId, redirectUri, Clock.systemUTC());
    }

    GitHubOAuthService(boolean enabled, String clientId, String redirectUri, Clock clock) {
        this.enabled = enabled;
        this.clientId = clientId;
        this.redirectUri = redirectUri;
        this.clock = clock;
    }

    public void checkAvailability() {
        if (!enabled) throw new Unavailable(false);
        if (clientId.isBlank() || !validRedirectUri()) throw new Unavailable(true);
    }

    public URI authorize(HttpSession session) {
        checkAvailability();
        String state = randomToken();
        String verifier = randomToken();
        URI location = UriComponentsBuilder.fromUriString("https://github.com/login/oauth/authorize")
                .queryParam("client_id", "{clientId}")
                .queryParam("redirect_uri", "{redirectUri}")
                .queryParam("scope", "{scope}")
                .queryParam("state", state)
                .queryParam("code_challenge", challenge(verifier))
                .queryParam("code_challenge_method", "S256")
                .encode().buildAndExpand(clientId, redirectUri, "read:user user:email").toUri();
        synchronized (session) {
            // 同一浏览器重新发起授权时，旧 state 立即失效。
            session.setAttribute(PENDING, new Pending(state, verifier, clock.instant().plus(LIFETIME)));
        }
        return location;
    }

    /** AUTH-05 将通过此方法取出验证器；校验、过期判定及消费在同一临界区完成。 */
    public Optional<String> consumeVerifier(HttpSession session, String state) {
        if (session == null) return Optional.empty();
        synchronized (session) {
            Pending pending = (Pending) session.getAttribute(PENDING);
            session.removeAttribute(PENDING);
            if (pending == null || state == null || !clock.instant().isBefore(pending.expiresAt())
                    || !pending.state().equals(state)) return Optional.empty();
            return Optional.of(pending.verifier());
        }
    }

    private boolean validRedirectUri() {
        try {
            URI uri = URI.create(redirectUri);
            boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null
                    && uri.getQuery() == null && ("https".equals(uri.getScheme())
                    || (local && "http".equals(uri.getScheme())));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String challenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private record Pending(String state, String verifier, Instant expiresAt) {
        @Override public String toString() { return "Pending[redacted]"; }
    }

    public static final class Unavailable extends RuntimeException {
        private final boolean enabled;
        Unavailable(boolean enabled) { this.enabled = enabled; }
        public boolean enabled() { return enabled; }
    }
}
