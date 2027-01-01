package org.yanyuan.volunteer.account.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.util.UriComponentsBuilder;

class GitHubOAuthServiceTest {
    private static String parameter(URI uri, String name) {
        return UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst(name);
    }

    @Test
    void stateIsBoundToSessionAndConsumedOnceWithPkceVerifier() throws Exception {
        var service = new GitHubOAuthService(true, "test-client", "http://localhost/callback");
        var owner = new MockHttpSession();
        var other = new MockHttpSession();
        URI location = service.authorize(owner);
        String state = parameter(location, "state");
        assertEquals(43, state.length());
        assertTrue(service.consumeVerifier(other, state).isEmpty());
        String verifier = service.consumeVerifier(owner, state).orElseThrow();
        assertEquals(parameter(location, "code_challenge"), Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
        assertFalse(location.toString().contains(verifier));
        assertTrue(service.consumeVerifier(owner, state).isEmpty());
        assertTrue(service.consumeVerifier(null, state).isEmpty());
    }

    @Test
    void newAuthorizationReplacesOldStateAndWrongStateCannotBeRetried() {
        var service = new GitHubOAuthService(true, "test-client", "http://localhost/callback");
        var session = new MockHttpSession();
        String oldState = parameter(service.authorize(session), "state");
        String newState = parameter(service.authorize(session), "state");
        assertNotEquals(oldState, newState);
        assertTrue(service.consumeVerifier(session, oldState).isEmpty());
        assertTrue(service.consumeVerifier(session, newState).isEmpty());
    }

    @Test
    void stateExpiresAtFiveMinutesWithoutSleeping() {
        Clock clock = mock(Clock.class);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        when(clock.instant()).thenReturn(start);
        var service = new GitHubOAuthService(true, "test-client", "http://localhost/callback", clock);
        var session = new MockHttpSession();
        String state = parameter(service.authorize(session), "state");
        when(clock.instant()).thenReturn(start.plusSeconds(300));
        assertTrue(service.consumeVerifier(session, state).isEmpty());
    }
}
