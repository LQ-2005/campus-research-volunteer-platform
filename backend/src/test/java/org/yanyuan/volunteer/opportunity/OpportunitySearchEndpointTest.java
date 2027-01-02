package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
@Transactional
class OpportunitySearchEndpointTest {
    private static final String PATH = "/api/v1/opportunities";
    private final UUID account = UUID.randomUUID();
    private final String prefix = UUID.randomUUID().toString();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    private Cookie session;

    @BeforeEach
    void signIn() {
        jdbc.update("INSERT INTO account(id) VALUES (?)", account);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", account);
        session = new Cookie("YY_SESSION", sessions.issue(account, List.of("PARTICIPANT"), "ACTIVE").token());
    }

    @AfterEach
    void signOut() {
        if (session != null) sessions.revoke(session.getValue());
    }

    private MockHttpServletRequestBuilder search() {
        return get(PATH).cookie(session).param("keyword", prefix);
    }

    private UUID activity(String status, String title) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, status, title, description, deadline_at,
                                        application_mode, capacity, occupied, eligibility)
                VALUES (?, ?, 'RESEARCH', ?, ?, ?, now(), 'REVIEW', 8, 3, '有访谈经验')
                """, id, account, status, prefix + title, prefix + " Data%_Test");
        return id;
    }

    private void slot(UUID id, int day, String location) {
        jdbc.update("""
                INSERT INTO schedule(id, opportunity_id, starts_at, ends_at, location)
                VALUES (?, ?, timestamptz '2030-01-01 00:00Z' + ? * interval '1 day',
                        timestamptz '2030-01-01 02:00Z' + ? * interval '1 day', ?)
                """, UUID.randomUUID(), id, day, day, location);
    }

    private static final String MINE = "/api/v1/me/opportunities";

    private void grantOrganizer() {
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())", account);
    }

    @Test
    void mineScopesCountsAndNonPublicRowsToCurrentOrganizer() throws Exception {
        grantOrganizer();
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", other);
        jdbc.update("UPDATE opportunity SET owner_id = ? WHERE id = ?", other, activity("DRAFT", "他人"));
        UUID draft = activity("DRAFT", "本人");
        for (String state : List.of("PENDING_REVIEW", "REJECTED", "WITHDRAWN", "RECRUITING", "IN_PROGRESS", "ENDED")) {
            activity(state, state);
        }
        mvc.perform(get(MINE).cookie(session).param("ownerId", other.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(7)).andExpect(jsonPath("$.items.length()").value(7))
                .andExpect(jsonPath("$.items[6].status").value("ENDED"));
        mvc.perform(get(MINE).cookie(session).param("status", "DRAFT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].opportunityId").value(draft.toString()));
        mvc.perform(get(MINE).cookie(session).param("page", "3").param("size", "3"))
                .andExpect(jsonPath("$.totalPages").value(3)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("ENDED"));
    }

    @Test
    void mineRequiresLoginAndAuditsDeniedAccess() throws Exception {
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(MINE).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id = ? AND action = 'OPP-07' AND result = 'DENIED'
                """, Integer.class, account));
        grantOrganizer();
        mvc.perform(get(MINE).cookie(session)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ORGANIZER'", account);
        mvc.perform(get(MINE).cookie(session)).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"status,UNKNOWN", "page,0", "size,21", "page,abc"})
    void mineRejectsInvalidFilters(String field, String value) throws Exception {
        grantOrganizer();
        mvc.perform(get(MINE).cookie(session).param(field, value)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID")).andExpect(jsonPath("$.field").value(field));
    }

    @Test
    void publicStatesSortByEndedThenStartThenId() throws Exception {
        for (String hidden : List.of("DRAFT", "PENDING_REVIEW", "REJECTED", "WITHDRAWN")) {
            slot(activity(hidden, hidden), 0, "不可见");
        }
        UUID ended = activity("ENDED", "已结束");
        UUID later = activity("RECRUITING", "招募中");
        UUID earlier = activity("IN_PROGRESS", "进行中");
        slot(ended, 0, "甲");
        slot(later, 2, "乙");
        slot(earlier, 1, "丙");
        mvc.perform(search()).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.items[0].opportunityId").value(earlier.toString()))
                .andExpect(jsonPath("$.items[1].opportunityId").value(later.toString()))
                .andExpect(jsonPath("$.items[2].opportunityId").value(ended.toString()));
    }

    @Test
    void combinedFiltersCountOneActivityAndSummarizeAllSlots() throws Exception {
        UUID id = activity("RECRUITING", "访谈");
        slot(id, 3, "最后一场");
        slot(id, 0, "第一场");
        slot(id, 2, "第二场");
        jdbc.update("INSERT INTO template(opportunity_id, candidate_pool) VALUES (?, true)", id);
        slot(activity("RECRUITING", "无关"), 8, "其他时间");
        mvc.perform(search().param("type", "RESEARCH").param("timeFrom", "2030-01-03T09:00:00+08:00")
                        .param("timeTo", "2030-01-04T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].startAt").value("2030-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.items[0].endAt").value("2030-01-04T02:00:00Z"))
                .andExpect(jsonPath("$.items[0].location").value("第一场"))
                .andExpect(jsonPath("$.items[0].capacity").value(8))
                .andExpect(jsonPath("$.items[0].remainingSeats").value(5))
                .andExpect(jsonPath("$.items[0].applicationMode").value("REVIEW"))
                .andExpect(jsonPath("$.items[0].candidatePoolEnabled").value(true))
                .andExpect(jsonPath("$.items[0].description").doesNotExist())
                .andExpect(jsonPath("$.items[0].ownerId").doesNotExist());
        mvc.perform(search().param("timeFrom", "2030-01-01T02:00:00Z").param("timeTo", "2030-01-02T23:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.totalPages").value(0)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(search().param("timeFrom", "2030-01-05T00:00:00Z")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(search().param("timeTo", "2030-01-01T00:00:00Z")).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void keywordMatchesLiteralTitleOrDescription() throws Exception {
        activity("RECRUITING", "Spring");
        jdbc.update("UPDATE opportunity SET description = ? WHERE owner_id = ?", prefix + " dataABtest", account);
        activity("RECRUITING", "调研");
        mvc.perform(get(PATH).cookie(session).param("keyword", "  " + prefix + " DATA%_test  "))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].title").value(prefix + "调研"));
        mvc.perform(get(PATH).cookie(session).param("keyword", prefix + "spring"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void surveyWithoutScheduleHasNoPrivateFields() throws Exception {
        activity("RECRUITING", "调研");
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, status, title, description, deadline_at)
                VALUES (?, ?, 'SURVEY', 'RECRUITING', ?, '问卷说明', now())
                """, UUID.randomUUID(), account, prefix + "问卷");
        mvc.perform(search().param("type", "SURVEY")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].type").value("SURVEY"))
                .andExpect(jsonPath("$.items[0].startAt").isEmpty())
                .andExpect(jsonPath("$.items[0].remainingSeats").isEmpty())
                .andExpect(jsonPath("$.items[0].candidatePoolEnabled").value(false))
                .andExpect(jsonPath("$.items[0].surveyUrl").doesNotExist())
                .andExpect(jsonPath("$.items[0].redirectUrl").doesNotExist())
                .andExpect(jsonPath("$.items[0].contact").doesNotExist());
        mvc.perform(search().param("type", "SURVEY").param("timeTo", "2030-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void fiveHundredActivitiesUseStablePagesAndRetainTotalsBeyondLastPage() throws Exception {
        jdbc.update("""
                WITH inserted AS (
                    INSERT INTO opportunity(id, owner_id, kind, status, title, description, deadline_at, capacity, application_mode)
                    SELECT gen_random_uuid(), ?, 'VOLUNTEER', CASE WHEN n <= 50 THEN 'ENDED' ELSE 'RECRUITING' END,
                           ? || n::text, '志愿', now(), 20, 'DIRECT' FROM generate_series(1, 500) n RETURNING id
                )
                INSERT INTO schedule(id, opportunity_id, starts_at, ends_at)
                SELECT gen_random_uuid(), id, now(), now() + interval '1 hour' FROM inserted
                """, account, prefix);
        var ids = jdbc.queryForList("SELECT id FROM opportunity WHERE owner_id = ? AND status = 'RECRUITING' ORDER BY id",
                UUID.class, account);
        mvc.perform(search().param("page", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(500)).andExpect(jsonPath("$.totalPages").value(25))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].opportunityId").value(ids.get(20).toString()))
                .andExpect(jsonPath("$.items[19].opportunityId").value(ids.get(39).toString()));
        mvc.perform(search().param("page", "25")).andExpect(jsonPath("$.items[0].status").value("ENDED"));
        mvc.perform(search().param("page", "2147483647")).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(500));
    }

    @Test
    void participantCanFindNewlyPublishedVolunteerActivity() throws Exception {
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())", account);
        var token = mvc.perform(options(PATH)).andReturn().getResponse().getCookie("XSRF-TOKEN");
        mvc.perform(post(PATH).cookie(session, token).header("X-XSRF-TOKEN", token.getValue())
                .contentType("application/json").content("""
                    {"type":"VOLUNTEER","title":"%s校园服务","description":"图书整理","capacity":10,
                     "deadline":"2099-04-01T00:00:00Z","applicationMode":"DIRECT",
                     "schedules":[{"startAt":"2099-04-02T00:00:00Z","endAt":"2099-04-02T02:00:00Z"}]}
                    """.formatted(prefix))).andExpect(status().isCreated());
        UUID reader = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", reader);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", reader);
        var participant = sessions.issue(reader, List.of("PARTICIPANT"), "ACTIVE");
        try {
            mvc.perform(get(PATH).cookie(new Cookie("YY_SESSION", participant.token())).param("type", "VOLUNTEER")
                            .param("keyword", prefix))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.items[0].status").value("RECRUITING"))
                    .andExpect(jsonPath("$.items[0].remainingSeats").value(10));
        } finally {
            sessions.revoke(participant.token());
        }
    }

    @ParameterizedTest
    @CsvSource({"page,0", "page,abc", "size,21", "size,-1", "type,OTHER", "timeFrom,2030-01-01", "timeTo,invalid"})
    void invalidFieldsAreIdentified(String field, String value) throws Exception {
        mvc.perform(search().param(field, value)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value(field)).andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void reversedRangeComparesInstants() throws Exception {
        mvc.perform(search().param("timeFrom", "2030-01-01T01:00:00Z").param("timeTo", "2030-01-01T08:00:00+08:00"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIME_RANGE_INVALID"));
    }

    @Test
    void missingAndBannedSessionsCannotReadActivityData() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.items").doesNotExist());
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", account);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isUnauthorized());
        assertTrue(sessions.find(session.getValue()).isEmpty());
    }
}
