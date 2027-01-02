package org.yanyuan.volunteer.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

@SpringBootTest(properties = {"app.roster.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@Transactional
class DecisionEndpointTest {
    private static final String PATH = "/api/v1/applications/{id}/decision";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    // 审计走独立事务或同事务，测试外层未提交的数据对外不可见，改用 Spy 验证调用。
    @MockitoSpyBean AuditService audit;
    private final List<Cookie> cookies = new ArrayList<>();
    private final UUID organizer = UUID.randomUUID();
    private Cookie owner, csrf;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", organizer);
        owner = signIn(organizer, "PARTICIPANT", "ORGANIZER");
        csrf = mvc.perform(options(PATH, UUID.randomUUID())).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    @AfterEach
    void signOut() {
        cookies.forEach(cookie -> sessions.revoke(cookie.getValue()));
    }

    private UUID account(String... roles) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        for (String role : roles) {
            jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, ?, now())", id, role);
        }
        return id;
    }

    private Cookie signIn(UUID account, String... roles) {
        Cookie cookie = new Cookie("YY_SESSION", sessions.issue(account, List.of(roles), "ACTIVE").token());
        cookies.add(cookie);
        return cookie;
    }

    private UUID activity(String mode, int capacity, int occupied, Instant start) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at,
                                        capacity, occupied, application_mode)
                VALUES (?, ?, '名单活动', '', 'VOLUNTEER', 'RECRUITING', ?, ?, ?, ?)
                """, id, organizer, Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS)), capacity, occupied, mode);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), id, Timestamp.from(start), Timestamp.from(start.plusSeconds(3600)));
        return id;
    }

    private UUID application(UUID opportunity, UUID person, String status, Instant submittedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at)
                VALUES (?, ?, ?, ?, 1, ?)
                """, id, opportunity, person, status, Timestamp.from(submittedAt));
        return id;
    }

    private void disclose(UUID application, List<String> codes, Map<String, String> encrypted) {
        jdbc.update("""
                INSERT INTO disclosure(application_id, granted_at, template_version, visible_phase, retain_until)
                VALUES (?, clock_timestamp(), 1, 'CONFIRMED', clock_timestamp() + interval '30 days')
                """, application);
        for (String code : codes) {
            jdbc.update("INSERT INTO disclosure_field(application_id, field_code) VALUES (?, ?)", application, code);
        }
        encrypted.forEach((code, value) -> jdbc.update(
                "INSERT INTO application_value(application_id, field_code, encrypted_value) VALUES (?, ?, ?)",
                application, code, encrypt(application, code, value)));
    }

    private byte[] encrypt(UUID application, String code, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(new byte[32], "AES"));
            cipher.updateAAD((application + ":" + code).getBytes(StandardCharsets.UTF_8));
            byte[] data = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(12 + data.length).put(cipher.getIV()).put(data).array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Cookie csrf() {
        return new Cookie("XSRF-TOKEN", csrf.getValue());
    }

    private int occupied(UUID opportunity) {
        return jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id = ?", Integer.class, opportunity);
    }

    @Test
    void requiresActivityOrganizerWithAudit() throws Exception {
        UUID id = activity("REVIEW", 10, 0, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID applicant = account("PARTICIPANT");
        UUID target = application(id, applicant, "PENDING", Instant.now());
        // 写接口先经过 CSRF 过滤器；带 CSRF 凭据但无会话才返回未认证。
        mvc.perform(post(PATH, target).cookie(csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        UUID outsider = account("PARTICIPANT");
        Cookie visitor = signIn(outsider, "PARTICIPANT");
        mvc.perform(post(PATH, target).cookie(visitor, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(audit).recordDecisionDenied(eq(outsider), eq(id), eq(target), any());
        // 运营者身份没有决定权。
        UUID operator = account("PARTICIPANT", "ADMIN");
        Cookie adminSession = signIn(operator, "PARTICIPANT", "ADMIN");
        mvc.perform(post(PATH, target).cookie(adminSession, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isForbidden());
        verify(audit).recordDecisionDenied(eq(operator), eq(id), eq(target), any());
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM application WHERE id = ?", String.class, target));

        mvc.perform(post(PATH, UUID.randomUUID()).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void confirmsPendingApplicationAndRevealsContact() throws Exception {
        UUID id = activity("REVIEW", 2, 1, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID applicant = account("PARTICIPANT");
        UUID target = application(id, applicant, "PENDING", Instant.parse("2030-01-01T00:00:00Z"));
        disclose(target, List.of("name"), Map.of("name", "张三"));

        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.applicationId").value(target.toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.opportunityId").value(id.toString()))
                .andExpect(jsonPath("$.contactExpired").value(false))
                .andExpect(jsonPath("$.contact.name").value("张三"));
        assertEquals("CONFIRMED", jdbc.queryForObject(
                "SELECT status FROM application WHERE id = ?", String.class, target));
        // 确认不扣减名额，预占保持不变。
        assertEquals(1, occupied(id));
        verify(audit).recordDecision(eq(organizer), eq(id), eq(target), any(), eq("CONFIRMED"));
    }

    @Test
    void rejectsPendingApplicationAndReleasesSeat() throws Exception {
        UUID id = activity("REVIEW", 2, 1, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID applicant = account("PARTICIPANT");
        UUID waiter = account("PARTICIPANT");
        UUID target = application(id, applicant, "PENDING", Instant.now());
        jdbc.update("INSERT INTO waitlist_entry(id, opportunity_id, participant_id, ticket) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), id, waiter, 1L);

        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.contact").doesNotExist());
        assertEquals("REJECTED", jdbc.queryForObject(
                "SELECT status FROM application WHERE id = ?", String.class, target));
        assertEquals(0, occupied(id));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM promotion_event WHERE opportunity_id = ? AND application_id = ?
                    AND status = 'PENDING'
                """, Integer.class, id, target));
        verify(audit).recordDecision(eq(organizer), eq(id), eq(target), any(), eq("REJECTED"));
    }

    @Test
    void confirmConflictKeepsPendingAndPreoccupation() throws Exception {
        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        UUID conflicting = activity("DIRECT", 10, 0, start);
        UUID target = activity("REVIEW", 2, 1, start.plusSeconds(1800));
        UUID applicant = account("PARTICIPANT");
        application(conflicting, applicant, "CONFIRMED", Instant.now());
        UUID pending = application(target, applicant, "PENDING", Instant.now());

        mvc.perform(post(PATH, pending).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"))
                .andExpect(jsonPath("$.details[0].opportunityId").value(conflicting.toString()));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM application WHERE id = ?", String.class, pending));
        assertEquals(1, occupied(target));
    }

    @Test
    void rejectsNonPendingStatesAndStartedActivity() throws Exception {
        UUID id = activity("REVIEW", 2, 1, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID confirmed = application(id, account("PARTICIPANT"), "CONFIRMED", Instant.now());
        UUID cancelled = application(id, account("PARTICIPANT"), "CANCELLED", Instant.now());
        mvc.perform(post(PATH, confirmed).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"))
                .andExpect(jsonPath("$.message").value("报名已确认"));
        mvc.perform(post(PATH, cancelled).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("当前报名状态不可审核"));
        // 活动已开始后不可审核。
        UUID started = activity("REVIEW", 2, 1, Instant.now().minusSeconds(3600));
        UUID pending = application(started, account("PARTICIPANT"), "PENDING", Instant.now());
        mvc.perform(post(PATH, pending).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("活动已开始或不可审核"));
    }

    @Test
    void replaysFirstResultForSameKey() throws Exception {
        UUID id = activity("REVIEW", 2, 1, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID target = application(id, account("PARTICIPANT"), "PENDING", Instant.now());
        String key = UUID.randomUUID().toString();
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        verify(audit, times(1)).recordDecision(eq(organizer), eq(id), eq(target), any(), eq("CONFIRMED"));
        // 同键换内容返回键复用冲突。
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void validatesBodyIdempotencyKeyAndCsrf() throws Exception {
        UUID id = activity("REVIEW", 2, 0, Instant.now().plus(2, ChronoUnit.DAYS));
        UUID target = application(id, account("PARTICIPANT"), "PENDING", Instant.now());
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"FOO\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("decision"));
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\",\"reason\":\"" + "长".repeat(501) + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.field").value("reason"));
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post(PATH, target).cookie(owner, csrf()).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(PATH, target).cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRM\"}"))
                .andExpect(status().isForbidden());
    }
}
