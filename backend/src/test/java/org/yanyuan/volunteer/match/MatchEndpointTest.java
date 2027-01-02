package org.yanyuan.volunteer.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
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

@SpringBootTest(properties = {"app.match.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MatchEndpointTest {
    private static final String PATH = "/api/v1/me/matches";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NamedParameterJdbcTemplate named;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    private final List<UUID> accounts = new ArrayList<>();
    private final UUID owner = UUID.randomUUID();
    private Cookie user, organizer;
    private UUID actor;

    @BeforeEach
    void setup() {
        // MATCH-01 全局扫描招募中活动，其他测试类遗留的数据会污染计数与断言，先按外键顺序清除。
        purgeLeftovers();
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
        accounts.add(owner);
        // 组织者仅用于越权用例，不建档案。
        UUID person = UUID.randomUUID();
        accounts.add(person);
        jdbc.update("INSERT INTO account(id) VALUES (?)", person);
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, effective_at)
                VALUES (?, 'ORGANIZER', now())
                """, person);
        organizer = new Cookie("YY_SESSION", sessions.issue(person, List.of("ORGANIZER"), "ACTIVE").token());
        user = participant();
        actor = accounts.getLast();
    }

    /** 清除其他测试类遗留的活动及其从属数据（MATCH-01 全局扫描，必须基于干净数据断言）。 */
    private void purgeLeftovers() {
        String foreign = "opportunity_id IN (SELECT id FROM opportunity WHERE owner_id <> :owner)";
        String foreignApp = "application_id IN (SELECT id FROM application WHERE " + foreign + ")";
        named.update("DELETE FROM survey_entry WHERE " + foreign, params());
        named.update("DELETE FROM decision_opportunity WHERE " + foreign, params());
        named.update("DELETE FROM promotion_event WHERE " + foreign, params());
        named.update("DELETE FROM waitlist_entry WHERE " + foreign, params());
        named.update("DELETE FROM invitation WHERE " + foreign, params());
        named.update("DELETE FROM audit_event WHERE " + foreign, params());
        named.update("DELETE FROM disclosure_field WHERE " + foreignApp, params());
        named.update("DELETE FROM disclosure WHERE " + foreignApp, params());
        named.update("DELETE FROM application_value WHERE " + foreignApp, params());
        named.update("DELETE FROM application WHERE " + foreign, params());
        named.update("DELETE FROM template_field WHERE " + foreign, params());
        named.update("DELETE FROM template WHERE " + foreign, params());
        // schedule 与 opportunity 级联，waitlist_consent/waitlist_field 随 waitlist_entry 级联。
        named.update("DELETE FROM opportunity WHERE owner_id <> :owner", params());
    }

    private java.util.Map<String, Object> params() {
        return java.util.Map.of("owner", owner);
    }

    private Cookie participant() {
        UUID person = UUID.randomUUID();
        accounts.add(person);
        jdbc.update("INSERT INTO account(id) VALUES (?)", person);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())",
                person);
        jdbc.update("""
                INSERT INTO profile(account_id, student_no, name, phone_cipher, class_name, grade, major)
                VALUES (?, ?, '学生', ?, '一班', '2025', '数学')
                """, person, person.toString(), new byte[40]);
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at)
                VALUES (?, ?, now() + interval '2 days', now() + interval '9 days')
                """, UUID.randomUUID(), person);
        return new Cookie("YY_SESSION", sessions.issue(person, List.of("PARTICIPANT"), "ACTIVE").token());
    }

    private UUID activity(String kind, String status, String eligibility, Instant begins, Instant ends) {
        UUID target = UUID.randomUUID();
        boolean survey = "SURVEY".equals(kind);
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at,
                                        capacity, application_mode, eligibility)
                VALUES (?, ?, ?, '', ?, ?, now() + interval '1 day', ?, ?, ?)
                """, target, owner, "活动-" + target.toString().substring(0, 6), kind, status,
                survey ? null : 10, survey ? null : "DIRECT", eligibility);
        if (begins != null) {
            jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), target, Timestamp.from(begins), Timestamp.from(ends));
        }
        return target;
    }

    private Instant at(long days, long hours) {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(days, ChronoUnit.DAYS).plusSeconds(hours * 3600);
    }

    private JsonNode list(Cookie session, String query) throws Exception {
        var result = mvc.perform(get(PATH + (query == null ? "" : query)).cookie(session))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private List<String> ids(JsonNode page) {
        var result = new ArrayList<String>();
        page.get("items").forEach(item -> result.add(item.get("opportunityId").asText()));
        return result;
    }

    @AfterEach
    void cleanup() {
        sessions.revoke(user.getValue());
        sessions.revoke(organizer.getValue());
        var params = Map.of("accounts", accounts, "owner", owner);
        String targets = "(SELECT id FROM opportunity WHERE owner_id = :owner)";
        named.update("DELETE FROM mail_outbox WHERE notification_id IN "
                + "(SELECT id FROM notification WHERE recipient_id IN (:accounts))", params);
        named.update("DELETE FROM notification WHERE recipient_id IN (:accounts)", params);
        named.update("DELETE FROM audit_event WHERE actor_id IN (:accounts)", params);
        named.update("""
                DELETE FROM application WHERE participant_id IN (:accounts)
                   OR opportunity_id IN """ + targets, params);
        named.update("DELETE FROM opportunity WHERE owner_id = :owner", params);
        for (String table : List.of("availability", "profile", "role_assignment")) {
            named.update("DELETE FROM " + table + " WHERE account_id IN (:accounts)", params);
        }
        named.update("DELETE FROM account WHERE id IN (:accounts)", params);
    }

    @Test
    void requiresParticipantSession() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(PATH).cookie(organizer)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void rejectsInvalidPaging() throws Exception {
        mvc.perform(get(PATH).queryParam("page", "0").cookie(user)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("page"));
        mvc.perform(get(PATH).queryParam("size", "21").cookie(user)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("size"));
    }

    @Test
    void incompleteProfileReturnsEmptyWithProfileRequired() throws Exception {
        // 无档案的参与者：契约要求 200 空列表并提示补全，不报错。
        UUID person = UUID.randomUUID();
        accounts.add(person);
        jdbc.update("INSERT INTO account(id) VALUES (?)", person);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())",
                person);
        Cookie fresh = new Cookie("YY_SESSION", sessions.issue(person, List.of("PARTICIPANT"), "ACTIVE").token());
        activity("VOLUNTEER", "RECRUITING", null, at(3, 0), at(3, 2));
        var body = list(fresh, null);
        assertTrue(body.get("profileRequired").asBoolean());
        assertEquals(0, body.get("items").size());
        assertEquals(0, body.get("total").asLong());
    }

    @Test
    void hardFiltersIneligibleAndUnavailable() throws Exception {
        UUID eligible = activity("VOLUNTEER", "RECRUITING", "2025", at(3, 0), at(3, 2));
        UUID ineligible = activity("VOLUNTEER", "RECRUITING", "2024", at(3, 0), at(3, 2));
        // 资格满足但时段在可用窗口之外（可用窗口为 2~9 天后）。
        UUID unavailable = activity("VOLUNTEER", "RECRUITING", null, at(20, 0), at(20, 2));
        // 非招募状态、已截止的候选不可推荐。
        activity("VOLUNTEER", "DRAFT", null, at(3, 0), at(3, 2));
        activity("VOLUNTEER", "RECRUITING", "2025", at(-5, 0), at(-5, 2));
        // 问卷无时段，不受可用窗口约束。
        UUID survey = activity("SURVEY", "RECRUITING", null, null, null);
        var page = list(user, null);
        assertEquals(2, page.get("total").asLong());
        var found = ids(page);
        assertTrue(found.contains(eligible.toString()));
        assertTrue(found.contains(survey.toString()));
        assertFalse(found.contains(ineligible.toString()));
        assertFalse(found.contains(unavailable.toString()));
    }

    @Test
    void scoresSortByAvailabilityCoverage() throws Exception {
        // 收窄可用窗口到第 3 天 0~2 点，使覆盖率可以区分满覆盖与半覆盖。
        jdbc.update("DELETE FROM availability WHERE account_id = ?", actor);
        Instant base = at(3, 0);
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at)
                VALUES (?, ?, ?, ?)
                """, UUID.randomUUID(), actor, Timestamp.from(base), Timestamp.from(base.plusSeconds(7200)));
        // 满覆盖：2 小时时段全部落在可用窗口内。
        UUID full = activity("VOLUNTEER", "RECRUITING", null, base, base.plusSeconds(7200));
        // 半覆盖：4 小时时段只有前 2 小时在窗口内。
        UUID half = activity("VOLUNTEER", "RECRUITING", null, base, base.plusSeconds(14400));
        var page = list(user, null);
        assertEquals(2, page.get("total").asLong());
        var items = ids(page);
        assertEquals(full.toString(), items.get(0));
        assertEquals(half.toString(), items.get(1));
        assertEquals(1.0, page.get("items").get(0).get("matchScore").asDouble());
        assertEquals(0.5, page.get("items").get(1).get("matchScore").asDouble());
        assertEquals("VOLUNTEER", page.get("items").get(0).get("type").asText());
        assertFalse(page.get("items").get(0).get("conflict").get("hasConflict").asBoolean());
    }

    @Test
    void marksConflictWithConfirmedApplications() throws Exception {
        // 已确认活动时段与候选 A 重叠、与候选 B 错开。
        UUID confirmed = activity("VOLUNTEER", "RECRUITING", null, at(3, 0), at(3, 2));
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version)
                VALUES (?, ?, ?, 'CONFIRMED', 1)
                """, UUID.randomUUID(), confirmed, actor);
        UUID overlap = activity("VOLUNTEER", "RECRUITING", null, at(3, 1), at(3, 3));
        UUID separate = activity("VOLUNTEER", "RECRUITING", null, at(5, 0), at(5, 2));
        var page = list(user, null);
        assertEquals(3, page.get("total").asLong());
        for (var item : page.get("items")) {
            if (overlap.toString().equals(item.get("opportunityId").asText())) {
                assertTrue(item.get("conflict").get("hasConflict").asBoolean());
                assertEquals(confirmed.toString(),
                        item.get("conflict").get("conflictingOpportunityIds").get(0).asText());
                assertTrue(item.get("conflict").get("reason").asText().contains("时段重叠"));
            } else {
                assertFalse(item.get("conflict").get("hasConflict").asBoolean());
                assertEquals(0, item.get("conflict").get("conflictingOpportunityIds").size());
            }
        }
    }

    @Test
    void paginatesResults() throws Exception {
        // 三个同分候选按开始时间升序分页。
        UUID first = activity("VOLUNTEER", "RECRUITING", null, at(3, 0), at(3, 2));
        UUID second = activity("VOLUNTEER", "RECRUITING", null, at(4, 0), at(4, 2));
        UUID third = activity("VOLUNTEER", "RECRUITING", null, at(6, 0), at(6, 2));
        var page = list(user, "?page=1&size=2");
        assertEquals(3, page.get("total").asLong());
        assertEquals(2, page.get("totalPages").asLong());
        var items = ids(page);
        assertEquals(2, items.size());
        assertEquals(first.toString(), items.get(0));
        assertEquals(second.toString(), items.get(1));
        var tail = list(user, "?page=2&size=2");
        assertEquals(List.of(third.toString()), ids(tail));
        assertEquals(2, tail.get("page").asInt());
        assertTrue(tail.get("profileRequired").asBoolean() == false);
    }
}
