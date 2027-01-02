package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

@SpringBootTest(properties = "app.opportunity.withdraw-enabled=true")
@AutoConfigureMockMvc
class OpportunityWithdrawEndpointTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @MockitoSpyBean AuditService audit;
    private final UUID id = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID confirmed = UUID.randomUUID();
    private final UUID invited = UUID.randomUUID();
    private final UUID waiting = UUID.randomUUID();
    private final String detail = "/api/v1/opportunities/" + id;
    private final String path = detail + "/withdraw";
    private Cookie session, csrf;

    @BeforeEach
    void prepare() throws Exception {
        for (UUID account : List.of(owner, other, confirmed, invited, waiting)) {
            jdbc.update("INSERT INTO account(id) VALUES (?)", account);
            jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", account);
        }
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, effective_at)
                VALUES (?, 'ORGANIZER', now()), (?, 'ORGANIZER', now())
                """, owner, other);
        session = new Cookie("YY_SESSION", sessions.issue(owner, List.of("PARTICIPANT", "ORGANIZER"), "ACTIVE").token());
        csrf = mvc.perform(options(path)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private void activity() {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at,
                                        capacity, occupied, application_mode)
                VALUES (?, ?, 'RESEARCH', ?, '访谈', 'RECRUITING', now() - interval '1 hour', 3, 3, 'REVIEW')
                """, id, owner, id.toString());
        jdbc.update("""
                INSERT INTO schedule(id, opportunity_id, starts_at, ends_at)
                VALUES (?, ?, now() + interval '1 day', now() + interval '2 days')
                """, UUID.randomUUID(), id);
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version)
                VALUES (?, ?, ?, 'PENDING', 1), (?, ?, ?, 'CONFIRMED', 1), (?, ?, ?, 'CANCELLED', 1)
                """, UUID.randomUUID(), id, other, UUID.randomUUID(), id, confirmed, UUID.randomUUID(), id, other);
        jdbc.update("""
                INSERT INTO invitation(id, opportunity_id, invitee_id, expires_at) VALUES (?, ?, ?, now() + interval '1 hour')
                """, UUID.randomUUID(), id, invited);
        jdbc.update("INSERT INTO waitlist_entry(id, opportunity_id, participant_id, ticket) VALUES (?, ?, ?, 1)",
                UUID.randomUUID(), id, waiting);
    }

    @AfterEach
    void cleanup() {
        if (session != null) sessions.revoke(session.getValue());
        for (String table : List.of("audit_event", "waitlist_entry", "invitation", "application", "schedule", "survey_entry")) {
            jdbc.update("DELETE FROM " + table + " WHERE opportunity_id = ?", id);
        }
        jdbc.update("DELETE FROM opportunity WHERE id = ?", id);
        for (UUID account : List.of(owner, other, confirmed, invited, waiting)) {
            jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", account);
            jdbc.update("DELETE FROM account WHERE id = ?", account);
        }
    }

    private MockHttpServletRequestBuilder withdraw() {
        return post(path).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private void assertState(boolean withdrawn) {
        assertEquals(withdrawn ? "WITHDRAWN" : "RECRUITING",
                jdbc.queryForObject("SELECT status FROM opportunity WHERE id = ?", String.class, id));
        assertEquals(withdrawn ? 0 : 3, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id = ?", Integer.class, id));
        assertEquals(withdrawn ? List.of("CANCELLED", "INVALIDATED", "INVALIDATED")
                        : List.of("CANCELLED", "CONFIRMED", "PENDING"),
                jdbc.queryForList("SELECT status FROM application WHERE opportunity_id = ? ORDER BY status", String.class, id));
        assertEquals(withdrawn ? "INVALIDATED" : "PENDING",
                jdbc.queryForObject("SELECT status FROM invitation WHERE opportunity_id = ?", String.class, id));
        assertEquals(withdrawn ? "EXPIRED" : "WAITING",
                jdbc.queryForObject("SELECT status FROM waitlist_entry WHERE opportunity_id = ?", String.class, id));
        assertEquals(withdrawn ? 1 : 0, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE opportunity_id = ? AND action = 'OPP-05' AND result = 'SUCCESS'
                """, Integer.class, id));
    }

    @Test
    void ownerCanWithdrawAfterRegistrationDeadlineBeforeStart() throws Exception {
        activity();
        mvc.perform(withdraw().cookie(session)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("WITHDRAWN")).andExpect(jsonPath("$.title").doesNotExist());
        assertState(true);
        mvc.perform(get(detail).cookie(session)).andExpect(jsonPath("$.status").value("WITHDRAWN"));
        mvc.perform(get("/api/v1/opportunities").cookie(session).param("keyword", id.toString()))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void concurrentWithdrawalHasOneWinner() throws Exception {
        activity();
        Callable<Integer> request = () -> mvc.perform(withdraw().cookie(session)).andReturn().getResponse().getStatus();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(request);
            var b = pool.submit(request);
            assertEquals(List.of(200, 409), List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))
                    .stream().sorted().toList());
        }
        assertState(true);
    }

    @Test
    void firstStartedSlotBlocksWithdrawal() throws Exception {
        activity();
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, now(), now()+interval '1 hour')",
                UUID.randomUUID(), id);
        mvc.perform(withdraw().cookie(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertState(false);
    }

    @Test
    void requiresCsrfSessionAndCurrentOwnership() throws Exception {
        activity();
        mvc.perform(post(path).cookie(session)).andExpect(status().isForbidden());
        mvc.perform(withdraw()).andExpect(status().isUnauthorized());
        var outsider = sessions.issue(other, List.of("PARTICIPANT", "ORGANIZER"), "ACTIVE");
        try {
            mvc.perform(withdraw().cookie(new Cookie("YY_SESSION", outsider.token()))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        } finally {
            sessions.revoke(outsider.token());
        }
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ORGANIZER'", owner);
        mvc.perform(withdraw().cookie(session)).andExpect(status().isForbidden());
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE opportunity_id = ? AND action = 'OPP-05' AND result = 'DENIED'
                """, Integer.class, id));
        assertState(false);
    }

    @Test
    void failedAuditRollsBackAllChanges() throws Exception {
        activity();
        AuditService target = AopTestUtils.getUltimateTargetObject(audit);
        doThrow(new IllegalStateException("test")).when(target).recordWithdrawal(owner, id);
        mvc.perform(withdraw().cookie(session)).andExpect(status().isInternalServerError());
        assertState(false);
    }

    @Test
    void withdrawnSurveyStopsRedirects() throws Exception {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at)
                VALUES (?, ?, 'SURVEY', '调查', '', 'RECRUITING', now() + interval '1 day')
                """, id, owner);
        jdbc.update("INSERT INTO survey_entry(opportunity_id, url, audience) VALUES (?, 'https://example.org', '{}')", id);
        mvc.perform(withdraw().cookie(session)).andExpect(status().isOk()).andExpect(jsonPath("$.surveyEntry").value(false));
        mvc.perform(get(detail + "/survey-redirect").cookie(session)).andExpect(status().isConflict());
    }
}
