package org.yanyuan.volunteer.account.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SessionStoreTest {
    @Test
    void expiresAtBoundaryAndCannotReappear() {
        Clock clock = mock(Clock.class);
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        when(clock.instant()).thenReturn(now);
        var sessions = new SessionStore(clock);
        var issued = sessions.issue(UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE");
        when(clock.instant()).thenReturn(issued.expiresAt().minusNanos(1));
        assertTrue(sessions.find(issued.token()).isPresent());
        when(clock.instant()).thenReturn(issued.expiresAt());
        assertTrue(sessions.find(issued.token()).isEmpty());
        when(clock.instant()).thenReturn(now);
        assertTrue(sessions.find(issued.token()).isEmpty());
        assertTrue(sessions.find(null).isEmpty());
        assertTrue(sessions.find("").isEmpty());
    }
}
