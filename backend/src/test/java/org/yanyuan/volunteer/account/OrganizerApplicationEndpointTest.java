package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
class OrganizerApplicationEndpointTest {
    private static final String PATH = "/api/v1/me/organizer-application";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    private final UUID id = UUID.randomUUID();
    private String token;
    private Cookie csrf;

    // 并发请求各自提交事务，测试账号需对两个连接可见。
    @BeforeEach
    void signIn() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", id);
        token = sessions.issue(id, List.of("PARTICIPANT"), "ACTIVE").token();
        csrf = mvc.perform(options(PATH)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    @AfterEach
    void cleanup() {
        sessions.revoke(token);
        jdbc.update("DELETE FROM audit_event WHERE actor_id = ?", id);
        jdbc.update("DELETE FROM organizer_request WHERE applicant_id = ?", id);
        jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", id);
        jdbc.update("DELETE FROM account WHERE id = ?", id);
    }

    private MockHttpServletRequestBuilder submit(String statement) {
        return post(PATH).cookie(new Cookie("YY_SESSION", token), csrf)
                .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json")
                .content("{\"statement\":\"" + statement + "\"}");
    }

    private int pendingCount() {
        return jdbc.queryForObject("SELECT count(*) FROM organizer_request WHERE applicant_id = ? AND status = 'PENDING'",
                Integer.class, id);
    }

    @Test
    @Transactional
    void otherApplicantsRequestsAreInvisibleEvenWithExplicitAccountId() throws Exception {
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", other);
        jdbc.update("INSERT INTO organizer_request(id, applicant_id, description) VALUES (?, ?, '其他申请')",
                UUID.randomUUID(), other);
        mvc.perform(get(PATH).cookie(new Cookie("YY_SESSION", token)).param("accountId", other.toString()))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void latestUsesSubmissionTimeAndReturnsReviewTimeOnlyForReviewedRequest() throws Exception {
        Cookie session = new Cookie("YY_SESSION", token);
        UUID first = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO organizer_request(id, applicant_id, description, status, submitted_at, reviewed_at)
                VALUES (?, ?, '首次申请', 'REJECTED', '2025-01-01 00:00:00+00', '2025-01-02 00:00:00+00')
                """, first, id);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationId").value(first.toString()))
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.submittedAt").value("2025-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.reviewedAt").value("2025-01-02T00:00:00Z"));
        mvc.perform(submit("补充材料")).andExpect(status().isCreated());
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(id.toString()))
                .andExpect(jsonPath("$.statement").value("补充材料"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reviewConclusion").isEmpty())
                .andExpect(jsonPath("$.reviewedAt").isEmpty());
    }

    @Test
    void duplicateDoesNotOverwritePendingApplicationOrGrantOrganizer() throws Exception {
        mvc.perform(submit("  首次申请  ")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").value(id.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.statement").value("首次申请"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty());
        mvc.perform(submit("重复提交")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(1, pendingCount());
        assertEquals("首次申请", jdbc.queryForObject(
                "SELECT description FROM organizer_request WHERE applicant_id = ?", String.class, id));
        assertEquals(List.of("PARTICIPANT"), jdbc.queryForList(
                "SELECT role FROM role_assignment WHERE account_id = ?", String.class, id));
    }

    @Test
    void rejectionAllowsNewApplicationAndPreservesHistory() throws Exception {
        mvc.perform(submit("首次申请")).andExpect(status().isCreated());
        jdbc.update("UPDATE organizer_request SET status = 'REJECTED', reviewed_at = now() WHERE applicant_id = ?", id);
        mvc.perform(submit("补充材料")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertEquals(1, pendingCount());
        assertEquals("首次申请", jdbc.queryForObject(
                "SELECT description FROM organizer_request WHERE applicant_id = ? AND status = 'REJECTED'", String.class, id));
    }

    @Test
    void concurrentSubmissionsCreateExactlyOnePendingApplication() throws Exception {
        var start = new CyclicBarrier(2);
        Callable<Integer> apply = () -> {
            start.await(5, TimeUnit.SECONDS);
            return mvc.perform(submit("并发申请")).andReturn().getResponse().getStatus();
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(apply);
            var second = executor.submit(apply);
            var statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertEquals(List.of(201, 409), statuses.stream().sorted().toList());
        }
        assertEquals(1, pendingCount());
    }

    @Test
    void revokedOrBannedAccountCannotUseOldSession() throws Exception {
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ?", id);
        var denied = mvc.perform(submit("申请")).andExpect(status().isForbidden()).andReturn().getResponse();
        String requestId = jdbc.queryForObject(
                "SELECT request_id::text FROM audit_event WHERE actor_id=? AND action='ROLE-01' AND result='DENIED'",
                String.class, id);
        assertTrue(denied.getContentAsString().contains(requestId));
        mvc.perform(get(PATH).cookie(new Cookie("YY_SESSION", token))).andExpect(status().isForbidden());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE actor_id=? AND action='ROLE-02' AND result='DENIED'",
                Integer.class, id));
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", id);
        mvc.perform(submit("申请")).andExpect(status().isUnauthorized());
        assertTrue(sessions.find(token).isEmpty());
        assertEquals(0, pendingCount());
    }
}
