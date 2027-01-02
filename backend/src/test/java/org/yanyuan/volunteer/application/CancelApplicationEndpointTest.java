package org.yanyuan.volunteer.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

@SpringBootTest(properties = {"app.application.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CancelApplicationEndpointTest {
    private static final String PATH = "/api/v1/applications/{id}/cancel";
    private static final String SUBMIT = "/api/v1/opportunities/{id}/applications";
    private static final String SUBMIT_BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate named;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    @MockitoSpyBean AuditService audit;
    private final List<UUID> accounts = new ArrayList<>();
    private final List<Cookie> cookies = new ArrayList<>();
    private final UUID owner = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();
    private final Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private UUID actor;
    private Cookie user, csrf;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
        accounts.add(owner);
        user = participant();
        actor = accounts.getLast();
        csrf = mvc.perform(options(PATH, UUID.randomUUID())).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private UUID account(String... roles) {
        UUID id = UUID.randomUUID();
        accounts.add(id);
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

    private Cookie participant() {
        UUID person = account("PARTICIPANT");
        jdbc.update("""
                INSERT INTO profile(account_id, student_no, name, phone_cipher, class_name, grade, major)
                VALUES (?, ?, '学生', ?, '一班', '2025', '数学')
                """, person, person.toString(), new byte[40]);
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at)
                VALUES (?, ?, now(), now() + interval '7 days')
                """, UUID.randomUUID(), person);
        return signIn(person, "PARTICIPANT");
    }

    private UUID activity(Instant begins, int capacity, String mode, int occupied) {
        UUID target = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at,
                                        capacity, occupied, application_mode)
                VALUES (?, ?, '志愿服务', '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day', ?, ?, ?)
                """, target, owner, capacity, occupied, mode);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), target, Timestamp.from(begins), Timestamp.from(begins.plusSeconds(3600)));
        return target;
    }

    private UUID application(UUID opportunity, UUID applicant, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at)
                VALUES (?, ?, ?, ?, 1, clock_timestamp())
                """, id, opportunity, applicant, status);
        return id;
    }

    private void waitQueue(UUID opportunity, int ticket) {
        jdbc.update("INSERT INTO waitlist_entry(id, opportunity_id, participant_id, ticket) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), opportunity, account("PARTICIPANT"), ticket);
    }

    @AfterEach
    void cleanup() {
        cookies.forEach(c -> sessions.revoke(c.getValue()));
        var params = Map.of("accounts", accounts, "owner", owner);
        String targets = "(SELECT id FROM opportunity WHERE owner_id = :owner)";
        String applications = "(SELECT id FROM application WHERE opportunity_id IN " + targets + ")";
        named.update("DELETE FROM mail_outbox WHERE notification_id IN (SELECT id FROM notification WHERE recipient_id IN (:accounts))", params);
        named.update("DELETE FROM notification WHERE recipient_id IN (:accounts)", params);
        named.update("DELETE FROM audit_event WHERE actor_id IN (:accounts) OR opportunity_id IN " + targets, params);
        named.update("DELETE FROM idempotency_record WHERE actor_id IN (:accounts)", params);
        for (String table : List.of("disclosure_field", "disclosure", "application_value")) {
            named.update("DELETE FROM " + table + " WHERE application_id IN " + applications, params);
        }
        for (String table : List.of("promotion_event", "waitlist_entry", "invitation", "application",
                "template_field", "template")) {
            named.update("DELETE FROM " + table + " WHERE opportunity_id IN " + targets, params);
        }
        named.update("DELETE FROM opportunity WHERE owner_id = :owner", params);
        for (String table : List.of("availability", "profile", "role_assignment")) {
            named.update("DELETE FROM " + table + " WHERE account_id IN (:accounts)", params);
        }
        named.update("DELETE FROM account WHERE id IN (:accounts)", params);
    }

    private MockHttpServletRequestBuilder cancel(UUID application, UUID requestKey, Cookie session) {
        return post(PATH, application).cookie(csrf, session).header("X-XSRF-TOKEN", csrf.getValue())
                .header("Idempotency-Key", requestKey);
    }

    private int occupied(UUID opportunity) {
        return jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id = ?", Integer.class, opportunity);
    }

    private String statusOf(UUID application) {
        return jdbc.queryForObject("SELECT status FROM application WHERE id = ?", String.class, application);
    }

    private int auditCount(UUID application, String result) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE application_id = ? AND action = 'APP-04' AND result = ?
                """, Integer.class, application, result);
    }

    private int promotionCount(UUID opportunity) {
        return jdbc.queryForObject("SELECT count(*) FROM promotion_event WHERE opportunity_id = ?", Integer.class,
                opportunity);
    }

    @Test
    void cancelsConfirmedApplicationAndReleasesSeat() throws Exception {
        UUID id = activity(start, 3, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        mvc.perform(cancel(application, key, user)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.applicationId").value(application.toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.remainingSeats").value(3))
                .andExpect(jsonPath("$.promotedWaitlistEntry").doesNotExist());
        assertEquals("CANCELLED", statusOf(application));
        assertEquals(0, occupied(id));
        assertEquals(1, auditCount(application, "CANCELLED"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE application_id = ? AND action = 'APP-04' AND request_id = ?
                """, Integer.class, application, key));
        assertEquals(0, promotionCount(id));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM idempotency_record
                WHERE actor_id = ? AND operation = 'APP-04' AND resource_id = ? AND request_key = ?
                  AND http_status = 200
                """, Integer.class, actor, application, key));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "CONFIRMED"})
    void cancelsBothActiveStatesExactlyOnce(String state) throws Exception {
        UUID id = activity(start, 3, "PENDING".equals(state) ? "REVIEW" : "DIRECT", 1);
        UUID application = application(id, actor, state);
        mvc.perform(cancel(application, key, user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationId").value(application.toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.remainingSeats").value(3))
                .andExpect(jsonPath("$.promotedWaitlistEntry").doesNotExist());
        assertEquals("CANCELLED", statusOf(application));
        assertEquals(0, occupied(id));
        assertEquals(1, auditCount(application, "CANCELLED"));
        // 取消后不再占用有效报名唯一索引，可重新报名。
        mvc.perform(post(SUBMIT, id).cookie(csrf, user).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(SUBMIT_BODY))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value(state));
        assertEquals(1, occupied(id));
    }

    @Test
    void replaysSameKeyWithoutReleasingTwice() throws Exception {
        UUID id = activity(start, 2, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        waitQueue(id, 1);
        String response = mvc.perform(cancel(application, key, user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingSeats").value(2))
                .andExpect(jsonPath("$.promotedWaitlistEntry").doesNotExist())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(1, promotionCount(id));
        assertEquals(0, occupied(id));
        mvc.perform(cancel(application, key, user)).andExpect(status().isOk()).andExpect(content().json(response));
        assertEquals(0, occupied(id));
        assertEquals(1, promotionCount(id));
        assertEquals(1, auditCount(application, "CANCELLED"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM idempotency_record
                WHERE actor_id = ? AND operation = 'APP-04' AND resource_id = ?
                """, Integer.class, actor, application));
        mvc.perform(cancel(application, UUID.randomUUID(), user)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(0, occupied(id));
        assertEquals(1, promotionCount(id));
        assertEquals(1, auditCount(application, "CANCELLED"));
    }

    @Test
    void replaysOriginalFailureUntilTheKeyExpires() throws Exception {
        UUID id = activity(Instant.now().minus(1, ChronoUnit.HOURS), 3, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        String response = mvc.perform(cancel(application, key, user)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        jdbc.update("UPDATE schedule SET starts_at = ?, ends_at = ? WHERE opportunity_id = ?",
                Timestamp.from(start), Timestamp.from(start.plusSeconds(3600)), id);
        mvc.perform(cancel(application, key, user)).andExpect(status().isConflict()).andExpect(content().json(response));
        assertEquals("CONFIRMED", statusOf(application));
        assertEquals(1, occupied(id));
        jdbc.update("""
                UPDATE idempotency_record SET created_at = now() - interval '25 hours', expires_at = now() - interval '1 hour'
                WHERE actor_id = ? AND resource_id = ? AND request_key = ?
                """, actor, application, key);
        mvc.perform(cancel(application, key, user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals("CANCELLED", statusOf(application));
        assertEquals(0, occupied(id));
    }

    @Test
    void rejectsStartedActivityWithdrawalAndNonActiveStates() throws Exception {
        UUID started = activity(Instant.now().minus(1, ChronoUnit.HOURS), 3, "DIRECT", 1);
        UUID active = application(started, actor, "CONFIRMED");
        mvc.perform(cancel(active, UUID.randomUUID(), user)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals("CONFIRMED", statusOf(active));
        assertEquals(1, occupied(started));
        assertEquals(0, auditCount(active, "CANCELLED"));

        // 多时段活动以最早开始时间为准，后续时段尚未开始也不能取消。
        UUID slots = activity(Instant.now().plus(1, ChronoUnit.HOURS), 3, "DIRECT", 1);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), slots, Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
                Timestamp.from(Instant.now().plus(30, ChronoUnit.MINUTES)));
        UUID multi = application(slots, actor, "CONFIRMED");
        mvc.perform(cancel(multi, UUID.randomUUID(), user)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals("CONFIRMED", statusOf(multi));
        assertEquals(1, occupied(slots));

        jdbc.update("UPDATE opportunity SET status = 'WITHDRAWN' WHERE id = ?", started);
        mvc.perform(cancel(active, UUID.randomUUID(), user)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        assertEquals(1, occupied(started));

        for (String state : List.of("CANCELLED", "REJECTED", "EXPIRED", "COMPLETED", "ABSENT", "INVALIDATED")) {
            UUID id = activity(start, 3, "DIRECT", 1);
            UUID application = application(id, actor, state);
            mvc.perform(cancel(application, UUID.randomUUID(), user)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
            assertEquals(state, statusOf(application));
            assertEquals(1, occupied(id));
            assertEquals(0, auditCount(application, "CANCELLED"));
            assertEquals(0, promotionCount(id));
        }
    }

    @Test
    void onlyOwnerCanCancelAndDeniedAttemptIsAudited() throws Exception {
        UUID id = activity(start, 3, "DIRECT", 1);
        Cookie other = participant();
        UUID otherId = accounts.getLast();
        UUID application = application(id, otherId, "CONFIRMED");
        mvc.perform(cancel(application, key, user)).andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertEquals("CONFIRMED", statusOf(application));
        assertEquals(1, occupied(id));
        assertEquals(0, promotionCount(id));
        assertEquals(1, auditCount(application, "DENIED"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id = ? AND action = 'APP-04' AND result = 'DENIED'
                  AND opportunity_id = ? AND application_id = ?
                """, Integer.class, actor, id, application));
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM idempotency_record WHERE actor_id = ? AND resource_id = ?
                """, Integer.class, actor, application));
        mvc.perform(cancel(application, key, other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        UUID organizer = account("ORGANIZER");
        Cookie organizerSession = signIn(organizer, "ORGANIZER");
        UUID admin = account("PARTICIPANT", "ADMIN");
        Cookie adminSession = signIn(admin, "PARTICIPANT", "ADMIN");
        UUID second = activity(start, 3, "DIRECT", 1);
        UUID secondApplication = application(second, actor, "CONFIRMED");
        for (Cookie session : List.of(organizerSession, adminSession)) {
            mvc.perform(cancel(secondApplication, UUID.randomUUID(), session)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        assertEquals("CONFIRMED", statusOf(secondApplication));
        assertEquals(1, occupied(second));
    }

    @Test
    void rejectsMalformedAndUnknownRequests() throws Exception {
        UUID id = activity(start, 3, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        mvc.perform(post(PATH, application).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", key.toString()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post(PATH, application).cookie(user).header("Idempotency-Key", key.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH, application).cookie(csrf, user).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post(PATH, application).cookie(csrf, user).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", "not-a-uuid"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/v1/applications/{id}/cancel", "not-a-uuid").cookie(csrf, user)
                        .header("X-XSRF-TOKEN", csrf.getValue()).header("Idempotency-Key", key.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.field").value("applicationId"));
        mvc.perform(cancel(UUID.randomUUID(), key, user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertEquals("CONFIRMED", statusOf(application));
        assertEquals(1, occupied(id));
        assertEquals(0, auditCount(application, "CANCELLED"));
    }

    @Test
    void registersPromotionEventOnlyWhenQueueWaitingAndActivityOpen() throws Exception {
        UUID id = activity(start, 1, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        waitQueue(id, 1);
        mvc.perform(cancel(application, key, user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingSeats").value(1))
                .andExpect(jsonPath("$.promotedWaitlistEntry").doesNotExist());
        assertEquals(1, promotionCount(id));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM promotion_event WHERE opportunity_id = ? AND application_id = ? AND status = 'PENDING'
                """, Integer.class, id, application));
        assertEquals("WAITING", jdbc.queryForObject(
                "SELECT status FROM waitlist_entry WHERE opportunity_id = ?", String.class, id));

        UUID empty = activity(start, 1, "DIRECT", 1);
        UUID noQueue = application(empty, actor, "CONFIRMED");
        mvc.perform(cancel(noQueue, UUID.randomUUID(), user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingSeats").value(1));
        assertEquals(0, promotionCount(empty));

        // 报名截止后、活动首次开始前仍可取消，但活动不再处于可补位窗口，不登记补位事件。
        UUID closed = activity(start, 1, "DIRECT", 1);
        jdbc.update("UPDATE opportunity SET deadline_at = now() - interval '1 hour' WHERE id = ?", closed);
        UUID afterDeadline = application(closed, actor, "CONFIRMED");
        waitQueue(closed, 1);
        mvc.perform(cancel(afterDeadline, UUID.randomUUID(), user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.remainingSeats").value(1));
        assertEquals(0, promotionCount(closed));
        assertEquals(0, occupied(closed));
    }

    @Test
    void concurrentRacingWithNewApplicationKeepsSeatForWaitlist() throws Exception {
        UUID id = activity(start, 1, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        waitQueue(id, 1);
        participant();
        Cookie newcomer = cookies.getLast();
        UUID applicationKey = UUID.randomUUID();
        UUID submitKey = UUID.randomUUID();
        var results = race(2, i -> i == 0 ? cancel(application, applicationKey, user)
                : post(SUBMIT, id).cookie(csrf, newcomer).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", submitKey.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(SUBMIT_BODY));
        assertEquals(1, results.stream().filter(r -> "CANCELLED".equals(r.path("status").asText())).count());
        assertEquals(1, results.stream().filter(r -> "SEAT_FULL".equals(r.path("code").asText())).count());
        assertEquals(0, occupied(id));
        assertEquals(1, promotionCount(id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM application WHERE opportunity_id = ?", Integer.class, id));
        assertEquals("WAITING", jdbc.queryForObject(
                "SELECT status FROM waitlist_entry WHERE opportunity_id = ?", String.class, id));
    }

    @Test
    void concurrentCancelsReleaseOnlyOnce() throws Exception {
        UUID sameKeyActivity = activity(start, 3, "DIRECT", 1);
        UUID sameKeyApplication = application(sameKeyActivity, actor, "CONFIRMED");
        var same = race(5, i -> cancel(sameKeyApplication, key, user));
        assertEquals(1, same.stream().distinct().count());
        assertTrue(same.getFirst().has("applicationId"));
        assertEquals("CANCELLED", statusOf(sameKeyApplication));
        assertEquals(0, occupied(sameKeyActivity));
        assertEquals(1, auditCount(sameKeyApplication, "CANCELLED"));

        UUID multiKeyActivity = activity(start, 3, "DIRECT", 1);
        UUID multiKeyApplication = application(multiKeyActivity, actor, "PENDING");
        var different = race(4, i -> cancel(multiKeyApplication, UUID.randomUUID(), user));
        assertEquals(1, different.stream().filter(r -> "CANCELLED".equals(r.path("status").asText())).count());
        assertEquals(3, different.stream().filter(r -> "STATE_CONFLICT".equals(r.path("code").asText())).count());
        assertEquals("CANCELLED", statusOf(multiKeyApplication));
        assertEquals(0, occupied(multiKeyActivity));
        assertEquals(1, auditCount(multiKeyApplication, "CANCELLED"));
        assertEquals(0, promotionCount(multiKeyActivity));
    }

    @Test
    void auditFailureRollsBackStatusSeatEventAndIdempotency() throws Exception {
        UUID id = activity(start, 3, "DIRECT", 1);
        UUID application = application(id, actor, "CONFIRMED");
        waitQueue(id, 1);
        AuditService target = AopTestUtils.getUltimateTargetObject(audit);
        doThrow(new IllegalStateException("test")).when(target).cancelled(eq(actor), eq(id), eq(application), eq(key));
        mvc.perform(cancel(application, key, user)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        assertEquals("CONFIRMED", statusOf(application));
        assertEquals(1, occupied(id));
        assertEquals(0, promotionCount(id));
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM idempotency_record WHERE actor_id = ? AND resource_id = ?
                """, Integer.class, actor, application));
        assertEquals(0, auditCount(application, "CANCELLED"));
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
                    int status = response.getStatus();
                    assertTrue(status == 200 || status == 201 || status == 409, "unexpected status " + status);
                    return json.readTree(response.getContentAsByteArray());
                }));
            }
            var results = new ArrayList<JsonNode>();
            for (var future : futures) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        }
    }
}
