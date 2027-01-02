package org.yanyuan.volunteer.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = {"app.application.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicationDetailEndpointTest {
    private static final String DETAIL = "/api/v1/applications/{id}";
    private static final String SUBMIT = "/api/v1/opportunities/{id}/applications";
    private static final String BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{"name":"学生甲","phone":"13800000001"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate named;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    private final List<UUID> accounts = new ArrayList<>();
    private final List<Cookie> cookies = new ArrayList<>();
    private final Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private UUID owner, administrator, actor, activity;
    private Cookie user, ownerCookie, adminCookie, csrf;

    @BeforeEach
    void setup() throws Exception {
        user = participant();
        actor = accounts.getLast();
        owner = account("ORGANIZER");
        ownerCookie = session(owner, "ORGANIZER");
        administrator = account("ADMIN");
        adminCookie = session(administrator, "ADMIN");
        activity = activity();
        csrf = mvc.perform(options(SUBMIT, activity)).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private UUID account(String role) {
        UUID id = UUID.randomUUID();
        accounts.add(id);
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, ?, now())", id, role);
        return id;
    }

    private Cookie session(UUID account, String role) {
        Cookie cookie = new Cookie("YY_SESSION", sessions.issue(account, List.of(role), "ACTIVE").token());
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
        return session(person, "PARTICIPANT");
    }

    private UUID activity() {
        UUID target = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at, capacity, application_mode)
                VALUES (?, ?, '志愿服务', '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day', 10, 'DIRECT')
                """, target, owner);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), target, Timestamp.from(start), Timestamp.from(start.plusSeconds(3600)));
        jdbc.update("INSERT INTO template(opportunity_id) VALUES (?)", target);
        jdbc.update("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, 'DISCLOSE', 'phone', true, '电话', 'STRING')
                """, target);
        // 姓名只用于报名收集，不在披露范围内；本人可见，组织者不可见。
        jdbc.update("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, 'APPLY', 'name', false, '姓名', 'STRING')
                """, target);
        return target;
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
        for (String table : List.of("promotion_event", "waitlist_entry", "invitation", "application", "template_field", "template")) {
            named.update("DELETE FROM " + table + " WHERE opportunity_id IN " + targets, params);
        }
        named.update("DELETE FROM opportunity WHERE owner_id = :owner", params);
        for (String table : List.of("availability", "profile", "role_assignment")) {
            named.update("DELETE FROM " + table + " WHERE account_id IN (:accounts)", params);
        }
        named.update("DELETE FROM account WHERE id IN (:accounts)", params);
    }

    private UUID submit() throws Exception {
        var body = mvc.perform(post(SUBMIT, activity).cookie(csrf, user)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json").content(BODY))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("applicationId").asText());
    }

    @Test
    void returnsRoleSpecificViewsAndAuditsNonSelfAccess() throws Exception {
        UUID application = submit();

        mvc.perform(get(DETAIL, application).cookie(user))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.applicationId").value(application.toString()))
                .andExpect(jsonPath("$.opportunityId").value(activity.toString()))
                .andExpect(jsonPath("$.opportunityTitle").value("志愿服务"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.startAt").isNotEmpty())
                .andExpect(jsonPath("$.endAt").isNotEmpty())
                .andExpect(jsonPath("$.contact.name").value("学生甲"))
                .andExpect(jsonPath("$.contact.phone").value("13800000001"))
                .andExpect(jsonPath("$.contactExpired").value(false));
        // 本人查看自己的报名不写审计。
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE actor_id=? AND action='APP-03'", Integer.class, actor));

        mvc.perform(get(DETAIL, application).cookie(ownerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.contact.phone").value("13800000001"))
                .andExpect(jsonPath("$.contact.name").doesNotExist())
                .andExpect(jsonPath("$.contactExpired").value(false));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id=? AND action='APP-03' AND result='SUCCESS'
                  AND application_id=? AND opportunity_id=?
                """, Integer.class, owner, application, activity));

        var operatorView = mvc.perform(get(DETAIL, application).cookie(adminCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.contactExpired").value(false)).andReturn().getResponse()
                .getContentAsString();
        assertFalse(operatorView.contains("13800000001"));
        assertFalse(operatorView.contains("学生甲"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id=? AND action='APP-03' AND result='SUCCESS'
                  AND application_id=?
                """, Integer.class, administrator, application));

        UUID otherOrganizer = account("ORGANIZER");
        Cookie otherCookie = session(otherOrganizer, "ORGANIZER");
        var denied = mvc.perform(get(DETAIL, application).cookie(otherCookie))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andReturn().getResponse().getContentAsString();
        UUID trace = UUID.fromString(json.readTree(denied).get("traceId").asText());
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id=? AND action='APP-03' AND result='DENIED'
                  AND application_id=? AND opportunity_id=? AND request_id=?
                """, Integer.class, otherOrganizer, application, activity, trace));

        mvc.perform(get(DETAIL, application)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(DETAIL, UUID.randomUUID()).cookie(user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(get("/api/v1/applications/not-a-uuid").cookie(user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void organizerSeesDisclosedContactOnlyAfterConfirmationAndNobodyAfterRetention() throws Exception {
        jdbc.update("UPDATE opportunity SET application_mode='REVIEW' WHERE id=?", activity);
        UUID application = submit();

        var pending = mvc.perform(get(DETAIL, application).cookie(ownerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.contactExpired").value(false)).andReturn().getResponse().getContentAsString();
        assertFalse(pending.contains("13800000001"));
        assertFalse(pending.contains("学生甲"));

        jdbc.update("UPDATE application SET status='CONFIRMED' WHERE id=?", application);
        mvc.perform(get(DETAIL, application).cookie(ownerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contact.phone").value("13800000001"))
                .andExpect(jsonPath("$.contact.name").doesNotExist());

        jdbc.update("""
                UPDATE disclosure SET granted_at=now()-interval '40 days', retain_until=now()-interval '1 day'
                WHERE application_id=?
                """, application);
        for (Cookie viewer : List.of(user, ownerCookie, adminCookie)) {
            var expired = mvc.perform(get(DETAIL, application).cookie(viewer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.contactExpired").value(true)).andReturn().getResponse().getContentAsString();
            assertFalse(expired.contains("13800000001"));
            assertFalse(expired.contains("学生甲"));
            assertTrue(json.readTree(expired).at("/contact").isNull());
        }
    }

    @Test
    void revokedDisclosureStopsContactWithoutMarkingRetentionExpiry() throws Exception {
        UUID application = submit();
        jdbc.update("UPDATE disclosure SET revoked_at=now() WHERE application_id=?", application);
        var response = mvc.perform(get(DETAIL, application).cookie(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactExpired").value(false)).andReturn().getResponse().getContentAsString();
        assertFalse(response.contains("13800000001"));
        assertFalse(response.contains("学生甲"));
    }
}
