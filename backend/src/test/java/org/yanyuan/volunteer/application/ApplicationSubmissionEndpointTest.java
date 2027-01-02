package org.yanyuan.volunteer.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.notification.mapper.ApplicationNotificationRepository;

@SpringBootTest(properties = {"app.application.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicationSubmissionEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/applications";
    private static final String BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{"phone":"13800000001"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate named;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    @MockitoSpyBean ApplicationNotificationRepository notifications;
    private final List<UUID> accounts = new ArrayList<>();
    private final List<Cookie> cookies = new ArrayList<>();
    private final UUID owner = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();
    private final Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private UUID actor, id;
    private Cookie user, csrf;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
        accounts.add(owner);
        user = participant();
        actor = accounts.getLast();
        id = activity(start);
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

    private UUID activity(Instant begins) {
        UUID target = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at, capacity, application_mode)
                VALUES (?, ?, '志愿服务', '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day', 10, 'DIRECT')
                """, target, owner);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), target, Timestamp.from(begins), Timestamp.from(begins.plusSeconds(3600)));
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
        // 并发请求独立提交，仅清理本用例生成的账号及其活动。
        var params = java.util.Map.of("accounts", accounts, "owner", owner);
        String targets = "(SELECT id FROM opportunity WHERE owner_id = :owner)";
        String applications = "(SELECT id FROM application WHERE opportunity_id IN " + targets + ")";
        named.update("DELETE FROM mail_outbox WHERE notification_id IN (SELECT id FROM notification WHERE recipient_id IN (:accounts))", params);
        named.update("DELETE FROM notification WHERE recipient_id IN (:accounts)", params);
        named.update("DELETE FROM audit_event WHERE actor_id IN (:accounts)", params);
        named.update("DELETE FROM idempotency_record WHERE actor_id IN (:accounts)", params);
        for (String table : List.of("disclosure_field", "disclosure", "application_value")) {
            named.update("DELETE FROM " + table + " WHERE application_id IN " + applications, params);
        }
        for (String table : List.of("promotion_event", "waitlist_entry", "invitation", "application", "template_field", "template")) {
            named.update("DELETE FROM " + table + " WHERE opportunity_id IN " + targets, params);
        }
        named.update("DELETE FROM opportunity WHERE owner_id = :owner", params);
        for (String table : List.of("availability", "profile", "role_assignment")) {
            named.update("DELETE FROM " + table + " WHERE account_id IN (:accounts)", params);
        }
        named.update("DELETE FROM account WHERE id IN (:accounts)", params);
    }

    private MockHttpServletRequestBuilder request(UUID target, UUID requestKey, Cookie session, String body) {
        return post(PATH, target).cookie(csrf, session).header("X-XSRF-TOKEN", csrf.getValue())
                .header("Idempotency-Key", requestKey).contentType("application/json").content(body);
    }

    private MockHttpServletRequestBuilder submit() {
        return request(id, UUID.randomUUID(), user, BODY);
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    @Test
    void detailOffersApplicationOnlyWhileEligibleAndNotRegistered() throws Exception {
        String detail = "/api/v1/opportunities/" + id;
        mvc.perform(get(detail).cookie(user)).andExpect(jsonPath("$.viewerCanApply").value(true));
        mvc.perform(submit()).andExpect(status().isCreated());
        mvc.perform(get(detail).cookie(user)).andExpect(jsonPath("$.viewerCanApply").value(false));
    }

    @Test
    void savesEncryptedSnapshotScopeAuditAndOutboxOnce() throws Exception {
        jdbc.update("UPDATE account SET mail_enabled=true, email_verified_at=now(), notification_email_enc=? WHERE id=?",
                new byte[]{1}, actor);
        var response = mvc.perform(request(id, key, user, BODY)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.remainingSeats").value(9)).andExpect(jsonPath("$.waitlistAvailable").value(false))
                .andReturn().getResponse().getContentAsString();
        var application = UUID.fromString(json.readTree(response).get("applicationId").asText());
        jdbc.update("UPDATE profile SET phone_cipher = ? WHERE account_id = ?", new byte[44], actor);
        var reordered = """
                {"contactSnapshot":{"phone":"13800000001"},"templateVersion":1,"disclosureConsent":true}
                """;
        mvc.perform(request(id, key, user, reordered)).andExpect(status().isCreated()).andExpect(content().json(response));
        mvc.perform(request(id, key, user, BODY.replace("0001", "0002"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        mvc.perform(submit()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_APPLICATION"));
        assertEquals(1, count("SELECT occupied FROM opportunity WHERE id=?"));
        assertEquals(1, count("""
                SELECT count(*) FROM application a JOIN disclosure d ON d.application_id=a.id
                JOIN disclosure_field f ON f.application_id=a.id JOIN audit_event e ON e.application_id=a.id
                JOIN notification n ON n.event_id=a.id JOIN mail_outbox m ON m.notification_id=n.id
                WHERE a.opportunity_id=? AND f.field_code='phone' AND d.template_version=1 AND e.action='APP-01'
                  AND n.type='APPLICATION_CONFIRMED' AND m.status='PENDING' AND d.retain_until>d.granted_at
                """));
        assertEquals(0, count("SELECT count(*) FROM idempotency_record WHERE resource_id=? AND response_body::text LIKE '%13800000001%'"));
        byte[] data = jdbc.queryForObject("""
                SELECT encrypted_value FROM application_value WHERE application_id=? AND field_code='phone' AND value_text IS NULL
                """, byte[].class, application);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(new byte[32], "AES"), new GCMParameterSpec(128, data, 0, 12));
        cipher.updateAAD((application + ":phone").getBytes(StandardCharsets.UTF_8));
        assertEquals("13800000001", new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8));
    }

    @Test
    void replaysOriginalFailureUntilTheKeyExpires() throws Exception {
        jdbc.update("UPDATE opportunity SET deadline_at=now() WHERE id=?", id);
        String response = mvc.perform(request(id, key, user, BODY)).andExpect(status().isConflict())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        jdbc.update("UPDATE opportunity SET deadline_at=now()+interval '1 day' WHERE id=?", id);
        mvc.perform(request(id, key, user, BODY)).andExpect(status().isConflict()).andExpect(content().json(response));
        jdbc.update("""
                UPDATE idempotency_record SET created_at=now()-interval '25 hours', expires_at=now()-interval '1 hour'
                WHERE resource_id=? AND actor_id=? AND request_key=?
                """, id, actor, key);
        mvc.perform(request(id, key, user, BODY)).andExpect(status().isCreated());
        assertEquals(1, count("SELECT occupied FROM opportunity WHERE id=?"));
    }

    @Test
    void applicationOnlyFieldIsSavedButNotDisclosed() throws Exception {
        jdbc.update("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, 'APPLY', 'experience', true, '经验', 'BOOLEAN')
                """, id);
        mvc.perform(submit()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.field").value("extraFields.experience"));
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(BODY);
        body.putObject("extraFields").put("experience", false);
        mvc.perform(request(id, key, user, body.toString())).andExpect(status().isCreated());
        assertEquals(1, count("""
                SELECT count(*) FROM application_value v JOIN application a ON a.id=v.application_id
                WHERE a.opportunity_id=? AND v.field_code='experience' AND v.encrypted_value IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM disclosure_field f
                                  WHERE f.application_id=a.id AND f.field_code=v.field_code)
                """));
    }

    @Test
    void validatesTemplateProfileAndEligibilityBeforeReserving() throws Exception {
        for (String body : List.of(BODY.replace("true", "false"), BODY.replace("true", "\"true\""),
                BODY.replace("13800000001", " "), BODY.replace("1,", "0,"))) {
            mvc.perform(request(id, UUID.randomUUID(), user, body)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"));
        }
        mvc.perform(request(id, key, user, BODY.replace("1,", "2,"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        jdbc.update("UPDATE opportunity SET eligibility='专业：物理' WHERE id=?", id);
        mvc.perform(submit()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ELIGIBILITY_FAILED"));
        jdbc.update("DELETE FROM availability WHERE account_id=?", actor);
        mvc.perform(submit()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PROFILE_INCOMPLETE"));
        assertEquals(0, count("SELECT occupied FROM opportunity WHERE id=?"));
        assertEquals(0, count("SELECT count(*) FROM application WHERE opportunity_id=?"));
    }

    @Test
    void rejectsUnauthorizedAndMalformedRequests() throws Exception {
        mvc.perform(post(PATH, id).cookie(user).contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post(PATH, id).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue()).header("Idempotency-Key", key)
                .contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH, id).cookie(csrf, user).header("X-XSRF-TOKEN", csrf.getValue())
                .contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(request(UUID.randomUUID(), key, user, BODY)).andExpect(status().isNotFound());
        jdbc.update("UPDATE role_assignment SET status='REVOKED' WHERE account_id=?", actor);
        mvc.perform(submit()).andExpect(status().isForbidden());
        assertEquals(0, count("SELECT occupied FROM opportunity WHERE id=?"));
    }

    @Test
    void blocksClosedWithdrawnAndSurveyActivities() throws Exception {
        for (String change : List.of("deadline_at=now()", "status='WITHDRAWN'",
                "status='RECRUITING', deadline_at=now()+interval '1 day', kind='SURVEY', capacity=NULL, application_mode=NULL")) {
            jdbc.update("UPDATE opportunity SET " + change + " WHERE id=?", id);
            mvc.perform(submit()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        }
        assertEquals(0, count("SELECT occupied FROM opportunity WHERE id=?"));
    }

    @Test
    void invitationAndQueueCannotBeBypassed() throws Exception {
        jdbc.update("""
                INSERT INTO invitation(id, opportunity_id, invitee_id, expires_at)
                VALUES (?, ?, ?, now()+interval '1 hour')
                """, UUID.randomUUID(), id, actor);
        mvc.perform(submit()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        jdbc.update("UPDATE invitation SET status='DECLINED' WHERE opportunity_id=?", id);
        jdbc.update("INSERT INTO waitlist_entry(id, opportunity_id, participant_id, ticket) VALUES (?,?,?,1)",
                UUID.randomUUID(), id, actor);
        mvc.perform(submit()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        jdbc.update("INSERT INTO promotion_event(id, opportunity_id, change_id, seat_no) VALUES (?,?,?,1)",
                UUID.randomUUID(), id, UUID.randomUUID());
        mvc.perform(request(id, key, participant(), BODY)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_FULL")).andExpect(jsonPath("$.details[0].waitlistAvailable").value(true));
        assertEquals(0, count("SELECT occupied FROM opportunity WHERE id=?"));
    }

    @Test
    void failureRollsBackAndTheSameKeyCanRetry() throws Exception {
        doThrow(new IllegalStateException("test")).doCallRealMethod().when(notifications).confirmed(eq(actor), any(), anyBoolean());
        mvc.perform(request(id, key, user, BODY)).andExpect(status().isInternalServerError());
        assertEquals(0, count("SELECT occupied FROM opportunity WHERE id=?"));
        assertEquals(0, count("SELECT count(*) FROM application WHERE opportunity_id=?"));
        assertEquals(0, count("SELECT count(*) FROM audit_event WHERE opportunity_id=?"));
        assertEquals(0, count("SELECT count(*) FROM idempotency_record WHERE resource_id=?"));
        mvc.perform(request(id, key, user, BODY)).andExpect(status().isCreated());
    }

    private List<JsonNode> race(int n, IntFunction<MockHttpServletRequestBuilder> action) throws Exception {
        var gate = new CyclicBarrier(n);
        var futures = new ArrayList<Future<JsonNode>>();
        try (var pool = Executors.newFixedThreadPool(n)) {
            for (int i = 0; i < n; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    gate.await(15, TimeUnit.SECONDS);
                    var response = mvc.perform(action.apply(index)).andReturn().getResponse();
                    assertTrue(response.getStatus() == 201 || response.getStatus() == 409, response::getContentType);
                    return json.readTree(response.getContentAsByteArray());
                }));
            }
            var results = new ArrayList<JsonNode>();
            for (var future : futures) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DIRECT", "REVIEW"})
    void fiftyUsersCompeteForTenSeats(String mode) throws Exception {
        jdbc.update("UPDATE opportunity SET application_mode=? WHERE id=?", mode, id);
        for (int i = 1; i < 50; i++) participant();
        var results = race(50, i -> request(id, key, cookies.get(i), BODY));
        boolean direct = mode.equals("DIRECT");
        String expected = direct ? "CONFIRMED" : "PENDING";
        assertEquals(10, results.stream().filter(r -> expected.equals(r.path("status").asText())).count());
        assertEquals(40, results.stream().filter(r -> "SEAT_FULL".equals(r.path("code").asText())
                && r.at("/details/0/waitlistAvailable").asBoolean()).count());
        assertEquals(10, count("SELECT occupied FROM opportunity WHERE id=?"));
        assertEquals(10, jdbc.queryForObject("SELECT count(*) FROM application WHERE opportunity_id=? AND status=?",
                Integer.class, id, expected));
        assertEquals(direct ? 0 : 10, count("SELECT count(*) FROM application WHERE opportunity_id=? AND deadline>submitted_at"));
    }

    @Test
    void concurrentSameKeyReplaysAndNewKeysRejectDuplicates() throws Exception {
        var results = race(5, i -> request(id, key, user, BODY));
        assertEquals(1, results.stream().distinct().count());
        assertTrue(results.getFirst().has("applicationId"));
        var other = activity(start.plusSeconds(3600));
        var distinct = race(5, i -> request(other, UUID.randomUUID(), user, BODY));
        assertEquals(1, distinct.stream().filter(r -> r.has("applicationId")).count());
        assertEquals(4, distinct.stream().filter(r -> "DUPLICATE_APPLICATION".equals(r.path("code").asText())).count());
        assertEquals(1, count("SELECT occupied FROM opportunity WHERE id=?"));
    }

    @Test
    void concurrentOverlappingActivitiesSerializeOnParticipant() throws Exception {
        UUID other = activity(start.plusSeconds(1800));
        var results = race(2, i -> request(i == 0 ? id : other, key, user, BODY));
        assertEquals(1, results.stream().filter(r -> r.has("applicationId")).count());
        var conflict = results.stream().filter(r -> "SCHEDULE_CONFLICT".equals(r.path("code").asText())).findFirst().orElseThrow();
        assertEquals("志愿服务", conflict.at("/details/0/title").asText());
        assertTrue(conflict.at("/details/0/startAt").isTextual());
        assertTrue(conflict.at("/details/0/endAt").isTextual());
    }
}
