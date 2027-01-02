package org.yanyuan.volunteer.governance;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.notification.mapper.OrganizerNotificationRepository;

@SpringBootTest(properties = "app.opportunity.unpublish-enabled=true")
@AutoConfigureMockMvc
class OpportunityReviewEndpointTest {
    private static final String BODY = "{\"reason\":\"  违规招募  \"}";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @MockitoSpyBean OrganizerNotificationRepository notifications;
    private final UUID id = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID participant = UUID.randomUUID();
    private final String detail = "/api/v1/opportunities/" + id;
    private final String path = detail + "/unpublish";
    private Cookie admin, organizer, reader, csrf;

    private Cookie account(UUID account, String role) {
        jdbc.update("INSERT INTO account(id) VALUES (?)", account);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, ?, now())", account, role);
        return new Cookie("YY_SESSION", sessions.issue(account, List.of(role), "ACTIVE").token());
    }

    @BeforeEach
    void setup() throws Exception {
        admin = account(operator, "ADMIN");
        organizer = account(owner, "ORGANIZER");
        reader = account(participant, "PARTICIPANT");
        csrf = mvc.perform(options(path)).andReturn().getResponse().getCookie("XSRF-TOKEN");
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at,
                                        capacity, occupied, application_mode)
                VALUES (?, ?, 'RESEARCH', ?, '访谈', 'RECRUITING', now() + interval '1 day', 1, 1, 'DIRECT')
                """, id, owner, id.toString());
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version)
                VALUES (?, ?, ?, 'CONFIRMED', 1)
                """, UUID.randomUUID(), id, participant);
    }

    @AfterEach
    void cleanup() {
        for (Cookie cookie : new Cookie[]{admin, organizer, reader}) {
            if (cookie != null) sessions.revoke(cookie.getValue());
        }
        jdbc.update("DELETE FROM audit_event WHERE actor_id IN (?, ?, ?)", operator, owner, participant);
        jdbc.update("DELETE FROM notification WHERE recipient_id IN (?, ?, ?)", operator, owner, participant);
        jdbc.update("DELETE FROM decision_opportunity WHERE opportunity_id = ?", id);
        jdbc.update("DELETE FROM decision WHERE operator_id = ?", operator);
        jdbc.update("DELETE FROM application WHERE opportunity_id = ?", id);
        jdbc.update("DELETE FROM opportunity WHERE id = ?", id);
        jdbc.update("DELETE FROM role_assignment WHERE account_id IN (?, ?, ?)", operator, owner, participant);
        jdbc.update("DELETE FROM account WHERE id IN (?, ?, ?)", operator, owner, participant);
    }

    private MockHttpServletRequestBuilder request(String json) {
        return post(path).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json").content(json);
    }

    private void assertState(boolean removed) {
        assertEquals(removed ? "WITHDRAWN:0" : "RECRUITING:1", jdbc.queryForObject(
                "SELECT status || ':' || occupied FROM opportunity WHERE id = ?", String.class, id));
        assertEquals(removed ? "INVALIDATED" : "CONFIRMED", jdbc.queryForObject(
                "SELECT status FROM application WHERE opportunity_id = ?", String.class, id));
        assertEquals(removed ? 1 : 0, jdbc.queryForObject(
                "SELECT count(*) FROM decision WHERE operator_id = ?", Integer.class, operator));
        assertEquals(removed ? 1 : 0, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE opportunity_id = ? AND action = 'OPP-06' AND result = 'SUCCESS'
                """, Integer.class, id));
        assertEquals(removed ? 2 : 0, jdbc.queryForObject(
                "SELECT count(*) FROM notification WHERE recipient_id IN (?, ?)", Integer.class, owner, participant));
    }

    @Test
    void unpublishRecordsDecisionAndShowsRestrictedHistory() throws Exception {
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("WITHDRAWN")).andExpect(jsonPath("$.title").doesNotExist());
        assertState(true);
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(DISTINCT n.recipient_id) FROM decision d
                JOIN decision_opportunity l ON d.id = l.decision_id
                JOIN audit_event a ON a.decision_id = d.id AND a.opportunity_id = l.opportunity_id
                JOIN notification n ON n.event_id = d.id
                WHERE l.opportunity_id = ? AND a.actor_id = ? AND d.operator_id = a.actor_id
                  AND d.action = 'UNPUBLISH' AND d.reason = '违规招募' AND a.reason = d.reason
                  AND a.occurred_at IS NOT NULL AND n.type = 'OPPORTUNITY_WITHDRAWN' AND n.content NOT LIKE '%违规招募%'
                """, Integer.class, id, operator));
        for (Cookie user : List.of(organizer, reader)) {
            mvc.perform(get(detail).cookie(user)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("WITHDRAWN")).andExpect(jsonPath("$.viewerCanApply").value(false))
                    .andExpect(jsonPath("$.reason").doesNotExist());
        }
        mvc.perform(get("/api/v1/opportunities").cookie(reader).param("keyword", id.toString()))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void requiresAdminSessionCsrfAndCurrentRole() throws Exception {
        mvc.perform(request(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).cookie(admin).contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(request(BODY).cookie(organizer)).andExpect(status().isForbidden());
        jdbc.update("UPDATE opportunity SET owner_id = ? WHERE id = ?", operator, id);
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isForbidden());
        jdbc.update("UPDATE opportunity SET owner_id = ? WHERE id = ?", owner, id);
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ?", operator);
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isForbidden());
        assertEquals(3, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE opportunity_id = ? AND action = 'OPP-06' AND result = 'DENIED'
                """, Integer.class, id));
        assertState(false);
    }

    @Test
    void validatesUnicodeReason() throws Exception {
        String reason = "😀".repeat(500);
        for (String json : List.of("{}", "{\"reason\":42}", "{\"reason\":\"  \"}", "{\"reason\":\"" + reason + "字\"}")) {
            mvc.perform(request(json).cookie(admin)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        assertState(false);
        mvc.perform(request("{\"reason\":\"" + reason + "\"}").cookie(admin)).andExpect(status().isOk());
    }

    @Test
    void rejectsMissingAndNonPublicActivities() throws Exception {
        mvc.perform(post("/api/v1/opportunities/{id}/unpublish", UUID.randomUUID()).cookie(admin, csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json").content(BODY))
                .andExpect(status().isNotFound());
        jdbc.update("UPDATE opportunity SET status = 'PENDING_REVIEW' WHERE id = ?", id);
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN_PROGRESS", "ENDED"})
    void canRemovePublicContentAfterStartWithoutChangingCompletedRecords(String state) throws Exception {
        jdbc.update("UPDATE opportunity SET status = ?, occupied = 0 WHERE id = ?", state, id);
        jdbc.update("UPDATE application SET status = 'COMPLETED' WHERE opportunity_id = ?", id);
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT status FROM application WHERE opportunity_id = ?", String.class, id));
    }

    @Test
    void throttlesRepeatedRequestsPerOperator() throws Exception {
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isOk());
        for (int i = 1; i < 60; i++) {
            mvc.perform(request(BODY).cookie(admin)).andExpect(status().isConflict());
        }
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        assertState(true);
    }

    @Test
    void concurrentUnpublishCommitsOnlyOnce() throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<Integer> call = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return mvc.perform(request(BODY).cookie(admin)).andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(call);
            var second = pool.submit(call);
            assertEquals(List.of(200, 409), List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))
                    .stream().sorted().toList());
        }
        assertState(true);
    }

    @Test
    void notificationFailureRollsBackDecisionAuditAndActivity() throws Exception {
        doThrow(new IllegalStateException("test")).when(notifications).unpublished(anySet(), any(), eq(id));
        mvc.perform(request(BODY).cookie(admin)).andExpect(status().isInternalServerError());
        assertState(false);
    }
}
