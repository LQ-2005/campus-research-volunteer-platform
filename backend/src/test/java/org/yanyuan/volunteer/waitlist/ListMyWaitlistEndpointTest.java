package org.yanyuan.volunteer.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = {"app.waitlist.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "spring.datasource.hikari.maximum-pool-size=2"})
@AutoConfigureMockMvc
@Transactional
class ListMyWaitlistEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/waitlist";
    private static final String LEAVE = "/api/v1/opportunities/{id}/waitlist/me";
    private static final String LIST = "/api/v1/me/waitlist";
    private static final String BODY = """
            {"templateVersion":1,"disclosureConsent":true,"contactSnapshot":{"phone":"13800000001"}}
            """;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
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
        id = activity(2, 2);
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

    private UUID waitlistId(UUID person, String status) {
        return jdbc.queryForObject("""
                SELECT id FROM waitlist_entry WHERE opportunity_id=? AND participant_id=? AND status=?
                """, UUID.class, id, person, status);
    }

    @Test
    void requiresParticipantSession() throws Exception {
        mvc.perform(get(LIST)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // 运营者身份没有候补列表。
        UUID admin = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", admin);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", admin);
        Cookie adminSession = new Cookie("YY_SESSION", sessions.issue(admin, List.of("ADMIN"), "ACTIVE").token());
        cookies.add(adminSession);
        mvc.perform(get(LIST).cookie(adminSession)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get(LIST).cookie(user).queryParam("page", "0")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("page"));
        mvc.perform(get(LIST).cookie(user).queryParam("size", "21")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.field").value("size"));
    }

    @Test
    void listsEntriesWithLivePositionsAndStatuses() throws Exception {
        mvc.perform(join(id, user)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(1));
        Cookie second = participant();
        UUID peer = accounts.getLast();
        mvc.perform(join(id, second)).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(2));

        mvc.perform(get(LIST).cookie(user)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items[0].waitlistId").value(waitlistId(actor, "WAITING").toString()))
                .andExpect(jsonPath("$.items[0].opportunityId").value(id.toString()))
                .andExpect(jsonPath("$.items[0].opportunityTitle").value("候补活动"))
                .andExpect(jsonPath("$.items[0].position").value(1))
                .andExpect(jsonPath("$.items[0].status").value("WAITING"))
                .andExpect(jsonPath("$.items[0].joinedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[0].promotionDeadline").doesNotExist());
        mvc.perform(get(LIST).cookie(second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].position").value(2));

        // 退出后本人条目保留为 CANCELLED，序号按加入时的票号顺序；前一人的有效序号实时前移。
        mvc.perform(delete(LEAVE, id).cookie(csrf, second).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNoContent());
        mvc.perform(get(LIST).cookie(second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].position").value(2));
        mvc.perform(get(LIST).cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].position").value(1));
    }

    @Test
    void paginatesNewestFirstAcrossOpportunities() throws Exception {
        UUID later = activity(2, 2);
        mvc.perform(join(id, user)).andExpect(status().isCreated());
        mvc.perform(join(later, user)).andExpect(status().isCreated());
        // 高负载下容器时钟可能停滞，两次入队可能拿到同一时间戳；显式错开 joined_at 使排序确定。
        jdbc.update("UPDATE waitlist_entry SET joined_at = now() - interval '1 minute' WHERE opportunity_id = ?", id);
        jdbc.update("UPDATE waitlist_entry SET joined_at = now() WHERE opportunity_id = ?", later);
        // 按加入时间倒序：最近的候补排在最前。
        String response = mvc.perform(get(LIST).cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.totalPages").value(1))
                .andReturn().getResponse().getContentAsString();
        JsonNode items = json.readTree(response).get("items");
        assertEquals(later.toString(), items.get(0).get("opportunityId").asText());
        assertEquals(id.toString(), items.get(1).get("opportunityId").asText());
        // 分页：每页一条，共两页。
        mvc.perform(get(LIST).cookie(user).queryParam("page", "1").queryParam("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].opportunityId").value(later.toString()));
        mvc.perform(get(LIST).cookie(user).queryParam("page", "2").queryParam("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].opportunityId").value(id.toString()));
        mvc.perform(get(LIST).cookie(user).queryParam("page", "3").queryParam("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void exposesPromotionDeadlineForPromotedEntry() throws Exception {
        mvc.perform(join(id, user)).andExpect(status().isCreated());
        Instant deadline = Instant.now().plus(12, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        UUID application = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, deadline)
                VALUES (?, ?, ?, 'PENDING', 1, ?)
                """, application, id, actor, Timestamp.from(deadline));
        jdbc.update("UPDATE waitlist_entry SET status='PROMOTED', application_id=? WHERE opportunity_id=? "
                + "AND participant_id=?", application, id, actor);
        mvc.perform(get(LIST).cookie(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("PROMOTED"))
                .andExpect(jsonPath("$.items[0].position").value(1))
                .andExpect(jsonPath("$.items[0].promotionDeadline").isNotEmpty());
        assertTrue(jdbc.queryForObject(
                "SELECT count(*) FROM waitlist_entry WHERE opportunity_id=? AND status='WAITING'",
                Integer.class, id) == 0);
    }
}
