package org.yanyuan.volunteer.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

@SpringBootTest(properties = {"app.waitlist.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        // 全量回归会缓存多个测试上下文，缩小独立上下文的连接池避免超出数据库连接上限。
        "spring.datasource.hikari.maximum-pool-size=2"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WaitlistJoinEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/waitlist";
    private static final String BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{"phone":"13800000001"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    @MockitoSpyBean AuditService audit;
    private final List<Cookie> cookies = new ArrayList<>();
    private final List<UUID> accounts = new ArrayList<>();
    private final UUID owner = UUID.randomUUID();
    private final Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private UUID actor, id;
    private Cookie user, csrf;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
        user = participant();
        actor = accounts.getLast();
        id = activity(1, 1);
        csrf = mvc.perform(options(PATH, id)).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private Cookie participant() {
        UUID person = UUID.randomUUID();
        accounts.add(person);
        jdbc.update("INSERT INTO account(id) VALUES (?)", person);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", person);
        jdbc.update("""
                INSERT INTO profile(account_id, student_no, name, phone_cipher, class_name, grade, major)
                VALUES (?, ?, '学生', ?, '一班', '2025', '数学')
                """, person, person.toString(), new byte[40]);
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at)
                VALUES (?, ?, now(), now() + interval '7 days')
                """, UUID.randomUUID(), person);
        Cookie cookie = new Cookie("YY_SESSION", sessions.issue(person, List.of("PARTICIPANT"), "ACTIVE").token());
        cookies.add(cookie);
        return cookie;
    }

    private UUID activity(int capacity, int occupied) {
        UUID target = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at,
                                        capacity, occupied, application_mode, eligibility)
                VALUES (?, ?, '候补活动', '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day',
                        ?, ?, 'DIRECT', NULL)
                """, target, owner, capacity, occupied);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), target, Timestamp.from(start), Timestamp.from(start.plusSeconds(3600)));
        jdbc.update("INSERT INTO template(opportunity_id) VALUES (?)", target);
        jdbc.update("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, 'DISCLOSE', 'phone', true, '电话', 'STRING')
                """, target);
        return target;
    }

    @AfterEach
    void cleanup() {
        cookies.forEach(c -> sessions.revoke(c.getValue()));
    }

    private MockHttpServletRequestBuilder request(UUID target, UUID requestKey, Cookie session, String body) {
        return post(PATH, target).cookie(csrf, session).header("X-XSRF-TOKEN", csrf.getValue())
                .header("Idempotency-Key", requestKey).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder join(UUID target) {
        return request(target, UUID.randomUUID(), user, BODY);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void requiresParticipantSessionAndExistingActivity() throws Exception {
        UUID target = activity(1, 1);
        // 写接口先经过 CSRF 过滤器；带 CSRF 凭据但无会话才返回未认证。
        mvc.perform(post(PATH, target).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // 运营者身份不能加入候补。
        UUID admin = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", admin);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", admin);
        Cookie adminSession = new Cookie("YY_SESSION", sessions.issue(admin, List.of("ADMIN"), "ACTIVE").token());
        cookies.add(adminSession);
        mvc.perform(request(target, UUID.randomUUID(), adminSession, BODY))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(join(UUID.randomUUID())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertEquals(0, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=?", target));
    }

    @Test
    void joinsFullActivityStoresSnapshotConsentAndAudit() throws Exception {
        UUID target = activity(1, 1);
        String response = mvc.perform(join(target)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.opportunityId").value(target.toString()))
                .andExpect(jsonPath("$.opportunityTitle").value("候补活动"))
                .andExpect(jsonPath("$.promotionDeadline").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        UUID waitlistId = UUID.fromString(json.readTree(response).get("waitlistId").asText());
        // 入队不占名额。
        assertEquals(1, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id=?", Integer.class, target));
        assertEquals(1, count("SELECT count(*) FROM waitlist_entry WHERE id=? AND status='WAITING'", waitlistId));
        assertEquals(1, count("""
                SELECT count(*) FROM waitlist_consent WHERE waitlist_id=? AND template_version=1
                  AND granted_at IS NOT NULL
                """, waitlistId));
        assertEquals(1, count("""
                SELECT count(*) FROM waitlist_field WHERE waitlist_id=? AND field_code='phone' AND allowed
                """, waitlistId));
        byte[] data = jdbc.queryForObject("""
                SELECT encrypted_value FROM waitlist_field WHERE waitlist_id=? AND field_code='phone'
                """, byte[].class, waitlistId);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(new byte[32], "AES"), new GCMParameterSpec(128, data, 0, 12));
        cipher.updateAAD((waitlistId + ":phone").getBytes(StandardCharsets.UTF_8));
        assertEquals("13800000001", new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8));
        verify(audit).queued(eq(actor), eq(target), eq(waitlistId), any());
        // 同一活动换键重复入队被拒绝，序号不变。
        mvc.perform(join(target)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_APPLICATION"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT ticket FROM waitlist_entry WHERE id=?", Long.class, waitlistId).intValue());
    }

    @Test
    void replaysSameKeyAndRejectsKeyReuse() throws Exception {
        UUID target = activity(1, 1);
        UUID key = UUID.randomUUID();
        String first = mvc.perform(request(target, key, user, BODY)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        // 键序不同的同一请求内容重放返回首次结果，不重复入队。
        String reordered = """
                {"contactSnapshot":{"phone":"13800000001"},"templateVersion":1,"disclosureConsent":true}
                """;
        mvc.perform(request(target, key, user, reordered)).andExpect(status().isCreated())
                .andExpect(content().json(first));
        assertEquals(1, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=?", target));
        // 同键不同内容返回幂等冲突。
        mvc.perform(request(target, key, user, BODY.replace("0001", "0002"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void rejectsJoinWhileSeatsRemain() throws Exception {
        UUID target = activity(1, 0);
        mvc.perform(join(target)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(0, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=?", target));
    }

    @Test
    void validatesTemplateConsentProfileAndEligibility() throws Exception {
        UUID target = activity(1, 1);
        mvc.perform(request(target, UUID.randomUUID(), user, BODY.replace("1,", "2,")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        mvc.perform(request(target, UUID.randomUUID(), user, BODY.replace("true", "false")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FIELD_INVALID"));
        mvc.perform(request(target, UUID.randomUUID(), user, BODY.replace("13800000001", " ")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FIELD_INVALID"));
        jdbc.update("UPDATE opportunity SET eligibility='专业：物理' WHERE id=?", target);
        mvc.perform(join(target)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ELIGIBILITY_FAILED"));
        jdbc.update("UPDATE opportunity SET eligibility=NULL WHERE id=?", target);
        jdbc.update("DELETE FROM availability WHERE account_id=?", actor);
        mvc.perform(join(target)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PROFILE_INCOMPLETE"));
        assertEquals(0, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=?", target));
    }

    @Test
    void blocksClosedActivities() throws Exception {
        UUID closed = activity(1, 1);
        jdbc.update("UPDATE opportunity SET deadline_at=now() WHERE id=?", closed);
        mvc.perform(join(closed)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        UUID started = activity(1, 1);
        jdbc.update("UPDATE schedule SET starts_at=now() - interval '1 hour', ends_at=now() + interval '1 hour' "
                + "WHERE opportunity_id=?", started);
        mvc.perform(join(started)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void positionsFollowTicketOrder() throws Exception {
        UUID target = activity(2, 2);
        mvc.perform(join(target)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(1));
        Cookie second = participant();
        mvc.perform(request(target, UUID.randomUUID(), second, BODY))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(2));
        assertEquals(2, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=? AND status='WAITING'", target));
    }

    @Test
    void activeApplicationBlocksJoin() throws Exception {
        UUID target = activity(1, 1);
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at)
                VALUES (?, ?, ?, 'PENDING', 1, now())
                """, UUID.randomUUID(), target, actor);
        mvc.perform(join(target)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(0, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=?", target));
    }
}
