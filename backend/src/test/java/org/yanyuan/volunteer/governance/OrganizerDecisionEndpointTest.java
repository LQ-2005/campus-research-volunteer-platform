package org.yanyuan.volunteer.governance;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.mapper.AuditRepository;

@SpringBootTest
@AutoConfigureMockMvc
class OrganizerDecisionEndpointTest {
    private static final String LIST = "/api/v1/admin/organizer-applications";
    private static final String MINE = "/api/v1/me/organizer-application";
    private static final String APPROVE = "{\"decision\":\"APPROVE\"}";
    private static final String REJECT = "{\"decision\":\"REJECT\",\"reason\":\"  请补充材料  \"}";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @MockitoSpyBean AuditRepository audit;
    private final UUID applicant = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID request = UUID.randomUUID();
    private final String path = LIST + "/" + request + "/decision";
    private Cookie user, admin, second, csrf;

    private Cookie account(UUID id, String role) {
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, ?, now())", id, role);
        return new Cookie("YY_SESSION", sessions.issue(id, List.of(role), "ACTIVE").token());
    }

    @BeforeEach
    void setup() throws Exception {
        user = account(applicant, "PARTICIPANT");
        admin = account(operator, "ADMIN");
        second = account(other, "ADMIN");
        jdbc.update("INSERT INTO organizer_request(id, applicant_id, description) VALUES (?, ?, '志愿服务')",
                request, applicant);
        csrf = mvc.perform(options(path)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    // 并发审核和独立拒绝审计使用不同连接，只清理本次生成的数据。
    @AfterEach
    void cleanup() {
        for (Cookie cookie : new Cookie[]{user, admin, second}) {
            if (cookie != null) sessions.revoke(cookie.getValue());
        }
        jdbc.update("DELETE FROM audit_event WHERE actor_id IN (?, ?, ?)", applicant, operator, other);
        jdbc.update("DELETE FROM notification WHERE recipient_id = ?", applicant);
        jdbc.update("DELETE FROM decision WHERE request_id = ?", request);
        jdbc.update("DELETE FROM organizer_request WHERE applicant_id = ? OR id = ?", applicant, request);
        jdbc.update("DELETE FROM role_assignment WHERE account_id IN (?, ?, ?)", applicant, operator, other);
        jdbc.update("DELETE FROM account WHERE id IN (?, ?, ?)", applicant, operator, other);
    }

    private MockHttpServletRequestBuilder decide(String json) {
        return post(path).contentType("application/json").content(json)
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class, request);
    }

    private void pending() {
        assertEquals(1, count("SELECT count(*) FROM organizer_request WHERE id = ? AND status = 'PENDING' AND reviewed_at IS NULL"));
        assertEquals(0, count("SELECT count(*) FROM decision WHERE request_id = ?"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ?", Integer.class, applicant));
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM role_assignment WHERE account_id = ? AND role = 'ORGANIZER'", Integer.class, applicant));
    }

    @Test
    void approvalRestoresRoleAndIsImmediatelyVisibleWithoutSigningInAgain() throws Exception {
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, status, effective_at)
                VALUES (?, 'ORGANIZER', 'REVOKED', now())
                """, applicant);
        mvc.perform(decide(APPROVE).cookie(admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.accountId").value(applicant.toString()))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty())
                .andExpect(jsonPath("$.reviewConclusion").value("审核通过"));
        mvc.perform(get("/api/v1/me").cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ORGANIZER"))
                .andExpect(jsonPath("$.roles[1]").value("PARTICIPANT"));
        mvc.perform(get(MINE).cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewConclusion").value("审核通过"));
        mvc.perform(decide(REJECT).cookie(second)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(1, count("""
                SELECT count(*) FROM decision d JOIN audit_event a ON a.decision_id = d.id
                WHERE d.request_id = ? AND d.action = 'APPROVE' AND a.actor_id = d.operator_id
                    AND a.result = 'APPROVED' AND a.occurred_at = d.decided_at
                """));
    }

    @Test
    void rejectionNotifiesApplicantAndShowsConclusionUntilResubmission() throws Exception {
        mvc.perform(decide(REJECT).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reviewConclusion").value("请补充材料"));
        assertEquals(1, count("""
                SELECT count(*) FROM notification n JOIN decision d ON n.event_id = d.id
                JOIN organizer_request r ON r.id = d.request_id JOIN audit_event a ON a.decision_id = d.id
                WHERE r.id = ? AND n.recipient_id = r.applicant_id AND d.reason = '请补充材料'
                    AND a.result = 'REJECTED'
                """));
        mvc.perform(get(MINE).cookie(user)).andExpect(jsonPath("$.reviewConclusion").value("请补充材料"));
        mvc.perform(get(LIST).cookie(admin).param("status", "REJECTED"))
                .andExpect(jsonPath("$.items[?(@.applicationId == '" + request + "')].reviewConclusion")
                        .value(org.hamcrest.Matchers.contains("请补充材料")));
        mvc.perform(post(MINE).cookie(user, csrf).header("X-XSRF-TOKEN", csrf.getValue())
                .contentType("application/json").content("{\"statement\":\"已补充\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.reviewConclusion").isEmpty());
    }

    @Test
    void invalidDecisionsDoNotChangeApplication() throws Exception {
        for (String body : List.of("{}", "{\"decision\":\"OTHER\"}", "{\"decision\":\"REJECT\"}",
                "{\"decision\":\"REJECT\",\"reason\":\"  \"}",
                "{\"decision\":\"APPROVE\",\"reason\":\"" + "甲".repeat(501) + "\"}")) {
            mvc.perform(decide(body).cookie(admin)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                    .andExpect(jsonPath("$.field").isNotEmpty());
        }
        mvc.perform(decide("{\"decision\":\"REJECT\",\"reason\":123}").cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post(LIST + "/" + UUID.randomUUID() + "/decision").cookie(admin, csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json").content(APPROVE))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        pending();
    }

    @Test
    void csrfSessionAndAdminEntryRequiredAndDenialIsTraceable() throws Exception {
        mvc.perform(post(path).cookie(admin).contentType("application/json").content(APPROVE))
                .andExpect(status().isForbidden());
        mvc.perform(decide(APPROVE)).andExpect(status().isUnauthorized());
        mvc.perform(decide(APPROVE).cookie(user)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.traceId").value(jdbc.queryForObject(
                        "SELECT request_id::text FROM audit_event WHERE actor_id = ? AND result = 'DENIED'",
                        String.class, applicant)));
        pending();
    }

    @Test
    void cannotReviewOwnRequest() throws Exception {
        jdbc.update("UPDATE organizer_request SET applicant_id = ? WHERE id = ?", operator, request);
        mvc.perform(decide(APPROVE).cookie(admin)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SELF_ACTION_NOT_ALLOWED"));
        pending();
    }

    @Test
    void approvalGrantsNewRoleAndAcceptsFiveHundredCodePoints() throws Exception {
        String reason = "甲".repeat(499) + "🌱";
        mvc.perform(decide("{\"decision\":\"APPROVE\",\"reason\":\"" + reason + "\"}").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reviewConclusion").value(reason));
        mvc.perform(get("/api/v1/me").cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ORGANIZER"))
                .andExpect(jsonPath("$.roles[1]").value("PARTICIPANT"));
    }

    @Test
    void deniedAuditFailureStillRejectsRequest() throws Exception {
        doThrow(new IllegalStateException()).when(audit).append(eq(applicant), isNull(), eq("DENIED"), any(), any());
        mvc.perform(decide(APPROVE).cookie(user)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        pending();
    }

    @Test
    void failedAuditRollsBackDecisionRoleAndNotification() throws Exception {
        doThrow(new IllegalStateException()).when(audit).append(eq(operator), any(), any(), any(), any());
        for (String body : List.of(APPROVE, REJECT)) {
            mvc.perform(decide(body).cookie(admin)).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
            pending();
        }
    }

    @Test
    void concurrentOperatorsOnlyCommitOneDecision() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return mvc.perform(decide(APPROVE).cookie(admin)).andReturn().getResponse().getStatus();
            });
            var secondResult = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return mvc.perform(decide(REJECT).cookie(second)).andReturn().getResponse().getStatus();
            });
            var codes = List.of(first.get(15, TimeUnit.SECONDS), secondResult.get(15, TimeUnit.SECONDS));
            assertEquals(List.of(200, 409), codes.stream().sorted().toList());
        }
        assertEquals(1, count("SELECT count(*) FROM decision WHERE request_id = ?"));
        assertEquals(1, count("""
                SELECT count(*) FROM decision d JOIN audit_event a ON a.decision_id = d.id
                JOIN organizer_request r ON r.id = d.request_id
                WHERE r.id = ? AND a.result = r.status AND (r.status = 'APPROVED') = EXISTS (
                    SELECT 1 FROM role_assignment WHERE account_id = r.applicant_id AND role = 'ORGANIZER')
                """));
    }
}
