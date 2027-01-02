package org.yanyuan.volunteer.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

@SpringBootTest(properties = {"app.waitlist.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "spring.datasource.hikari.maximum-pool-size=2"})
@AutoConfigureMockMvc
@Transactional
class LeaveWaitlistEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/waitlist";
    private static final String LEAVE = "/api/v1/opportunities/{id}/waitlist/me";
    private static final String BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{"phone":"13800000001"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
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
    void signOut() {
        cookies.forEach(cookie -> sessions.revoke(cookie.getValue()));
    }

    private MockHttpServletRequestBuilder join(UUID target, Cookie session) {
        return post(PATH, target).cookie(csrf, session).header("X-XSRF-TOKEN", csrf.getValue())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(BODY);
    }

    private MockHttpServletRequestBuilder leave(UUID target, Cookie session) {
        return delete(LEAVE, target).cookie(csrf, session).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private long ticket(UUID opportunity, UUID person) {
        return jdbc.queryForObject("""
                SELECT ticket FROM waitlist_entry
                WHERE opportunity_id=? AND participant_id=? AND status='WAITING'
                """, Long.class, opportunity, person);
    }

    @Test
    void requiresSelfSessionAndExistingWaitingEntry() throws Exception {
        // 写接口先经过 CSRF 过滤器；带 CSRF 凭据但无会话才返回未认证。
        mvc.perform(delete(LEAVE, id).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // 运营者身份不能退出候补。
        UUID admin = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", admin);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", admin);
        Cookie adminSession = new Cookie("YY_SESSION", sessions.issue(admin, List.of("ADMIN"), "ACTIVE").token());
        cookies.add(adminSession);
        mvc.perform(leave(id, adminSession)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(leave(UUID.randomUUID(), user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(leave(id, user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void leavesWaitingEntryAndClearsTempData() throws Exception {
        mvc.perform(join(id, user)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(1));
        UUID entry = jdbc.queryForObject(
                "SELECT id FROM waitlist_entry WHERE opportunity_id=? AND participant_id=?", UUID.class, id, actor);
        assertTrue(count("SELECT count(*) FROM waitlist_consent WHERE waitlist_id=?", entry) > 0);

        mvc.perform(leave(id, user)).andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT status FROM waitlist_entry WHERE id=?", String.class, entry));
        assertEquals(0, count("SELECT count(*) FROM waitlist_consent WHERE waitlist_id=?", entry));
        assertEquals(0, count("SELECT count(*) FROM waitlist_field WHERE waitlist_id=?", entry));
        // 入队不占名额，退出同样不改变占用。
        assertEquals(1, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id=?", Integer.class, id));
        assertEquals(1, count("""
                SELECT count(*) FROM audit_event WHERE actor_id=? AND opportunity_id=? AND action='WL-02'
                  AND result='CANCELLED'
                """, actor, id));
        // 已退出后再次退出返回 404。
        mvc.perform(leave(id, user)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void recalculatesPositionsAndAllowsRejoin() throws Exception {
        UUID target = activity(2, 2);
        mvc.perform(join(target, user)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(1));
        Cookie second = participant();
        UUID peer = accounts.getLast();
        mvc.perform(join(target, second)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(2));

        mvc.perform(leave(target, user)).andExpect(status().isNoContent());
        // 后续序号由服务端按 WAITING 票号实时重算，原票号不变。
        assertEquals(1, count("""
                SELECT count(*) FROM waitlist_entry WHERE opportunity_id=? AND status='WAITING' AND ticket <= ?
                """, target, ticket(target, peer)));
        assertEquals(1, count("SELECT count(*) FROM waitlist_entry WHERE opportunity_id=? AND status='WAITING'", target));
        // 退出者可重新入队，排在队尾。
        mvc.perform(join(target, user)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(2));
        assertTrue(ticket(target, actor) > ticket(target, peer));
    }
}
