package org.yanyuan.volunteer.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MyApplicationsEndpointTest {
    private static final String PATH = "/api/v1/me/applications";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    private final List<Cookie> cookies = new ArrayList<>();
    private UUID owner;
    private UUID participant;
    private Cookie user;

    @BeforeEach
    void setup() {
        owner = account("PARTICIPANT");
        participant = account("PARTICIPANT");
        user = signIn(participant, "PARTICIPANT");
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

    private UUID opportunity(String title, Instant start, Instant end) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at, capacity, application_mode)
                VALUES (?, ?, ?, '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day', 10, 'DIRECT')
                """, id, owner, title);
        schedule(id, start, end);
        return id;
    }

    private void schedule(UUID opportunity, Instant start, Instant end) {
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), opportunity, Timestamp.from(start), Timestamp.from(end));
    }

    private UUID apply(UUID opportunity, UUID applicant, String status, Instant submittedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at)
                VALUES (?, ?, ?, ?, 1, ?)
                """, id, opportunity, applicant, status, Timestamp.from(submittedAt));
        return id;
    }

    @Test
    void requiresActiveParticipantSession() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        Cookie organizer = signIn(account("ORGANIZER"), "ORGANIZER");
        mvc.perform(get(PATH).cookie(organizer)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(header().string("Cache-Control", "no-store"));
        Cookie admin = signIn(account("PARTICIPANT", "ADMIN"), "PARTICIPANT", "ADMIN");
        mvc.perform(get(PATH).cookie(admin)).andExpect(status().isForbidden());
        jdbc.update("UPDATE account SET status='BANNED' WHERE id=?", participant);
        mvc.perform(get(PATH).cookie(user)).andExpect(status().isUnauthorized());
    }

    @Test
    void returnsEmptyPageWithoutApplications() throws Exception {
        mvc.perform(get(PATH).cookie(user)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void listsOnlyOwnApplicationsNewestFirstWithSlotSummary() throws Exception {
        Instant base = Instant.parse("2030-05-01T00:00:00Z");
        String[] statuses = {"PENDING", "CONFIRMED", "CANCELLED", "REJECTED", "EXPIRED", "COMPLETED", "ABSENT",
                "INVALIDATED"};
        Instant submitted = Instant.parse("2030-01-01T00:00:00Z");
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < statuses.length; i++) {
            UUID opportunity = opportunity("活动" + statuses[i],
                    base.plusSeconds(i * 7200L), base.plusSeconds(i * 7200L + 3600));
            if (i == statuses.length - 1) {
                // 多时段活动取最早开始与最晚结束。
                schedule(opportunity, base.minusSeconds(3600), base.plusSeconds(57600));
            }
            ids.add(apply(opportunity, participant, statuses[i], submitted.plusSeconds(i * 60L)));
        }
        UUID outsider = account("PARTICIPANT");
        UUID otherOpp = opportunity("他人活动", base, base.plusSeconds(3600));
        UUID otherId = apply(otherOpp, outsider, "CONFIRMED", Instant.parse("2031-01-01T00:00:00Z"));

        String body = mvc.perform(get(PATH).cookie(user)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(8)).andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items.length()").value(8))
                .andExpect(jsonPath("$.items[0].applicationId").value(ids.getLast().toString()))
                .andExpect(jsonPath("$.items[0].opportunityTitle").value("活动INVALIDATED"))
                .andExpect(jsonPath("$.items[0].status").value("INVALIDATED"))
                .andExpect(jsonPath("$.items[0].submittedAt").value("2030-01-01T00:07:00Z"))
                .andExpect(jsonPath("$.items[0].startAt").value("2030-04-30T23:00:00Z"))
                .andExpect(jsonPath("$.items[0].endAt").value("2030-05-01T16:00:00Z"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains(otherId.toString()));
        for (int i = 1; i < statuses.length; i++) {
            int expected = statuses.length - 1 - i;
            mvc.perform(get(PATH).cookie(user))
                    .andExpect(jsonPath("$.items[" + i + "].applicationId").value(ids.get(expected).toString()))
                    .andExpect(jsonPath("$.items[" + i + "].status").value(statuses[expected]));
        }
    }

    @Test
    void filtersByStatusAndPaginatesWithStableOrder() throws Exception {
        Instant base = Instant.parse("2030-06-01T00:00:00Z");
        Instant same = Instant.parse("2030-02-01T12:00:00Z");
        for (int i = 0; i < 3; i++) {
            UUID opportunity = opportunity("已确认" + i,
                    base.plusSeconds(i * 7200L), base.plusSeconds(i * 7200L + 3600));
            apply(opportunity, participant, "CONFIRMED", same);
        }
        UUID pendingId = apply(opportunity("待确认", base.plusSeconds(36000), base.plusSeconds(39600)),
                participant, "PENDING", Instant.parse("2030-03-01T00:00:00Z"));
        var ordered = jdbc.queryForList("""
                SELECT id FROM application WHERE participant_id = ? AND status = 'CONFIRMED'
                ORDER BY submitted_at DESC, id DESC
                """, UUID.class, participant);
        assertEquals(3, ordered.size());

        mvc.perform(get(PATH).cookie(user).param("status", "CONFIRMED").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].applicationId").value(ordered.get(0).toString()))
                .andExpect(jsonPath("$.items[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[1].applicationId").value(ordered.get(1).toString()));
        mvc.perform(get(PATH).cookie(user).param("status", "CONFIRMED").param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].applicationId").value(ordered.get(2).toString()));
        mvc.perform(get(PATH).cookie(user).param("status", "CONFIRMED").param("page", "9").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(PATH).cookie(user).param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].applicationId").value(pendingId.toString()));
    }

    @Test
    void rejectsInvalidFiltersAndMalformedParameters() throws Exception {
        for (String status : List.of("confirmed", "UNKNOWN", "")) {
            mvc.perform(get(PATH).cookie(user).param("status", status))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                    .andExpect(jsonPath("$.field").value("status"));
        }
        for (String page : List.of("0", "-1")) {
            mvc.perform(get(PATH).cookie(user).param("page", page))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                    .andExpect(jsonPath("$.field").value("page"));
        }
        for (String size : List.of("0", "21")) {
            mvc.perform(get(PATH).cookie(user).param("size", size))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                    .andExpect(jsonPath("$.field").value("size"));
        }
        mvc.perform(get(PATH).cookie(user).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.field").value("page"));
        mvc.perform(get(PATH).cookie(user).param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.field").value("size"));
    }
}
