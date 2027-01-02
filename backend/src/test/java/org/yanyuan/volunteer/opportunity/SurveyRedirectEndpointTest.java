package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
class SurveyRedirectEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/survey-redirect";
    private static final String URL = "https://example.org/private?form=1&lang=zh";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @Autowired ObjectMapper json;
    private final UUID owner = UUID.randomUUID();
    private final UUID reader = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();
    private final Instant deadline = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS);
    private Cookie session;

    @BeforeEach
    void prepare() {
        jdbc.update("INSERT INTO account(id) VALUES (?), (?)", owner, reader);
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, effective_at)
                VALUES (?, 'PARTICIPANT', now()), (?, 'ORGANIZER', now()), (?, 'PARTICIPANT', now())
                """, owner, owner, reader);
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at)
                VALUES (?, ?, 'SURVEY', '调查', '', 'RECRUITING', ?)
                """, id, owner, java.sql.Timestamp.from(deadline));
        jdbc.update("INSERT INTO survey_entry(opportunity_id, url, audience) VALUES (?, ?, '{}')", id, URL);
        session = new Cookie("YY_SESSION", sessions.issue(reader, List.of("PARTICIPANT"), "ACTIVE").token());
    }

    @AfterEach
    void cleanup() {
        if (session != null) sessions.revoke(session.getValue());
        jdbc.update("DELETE FROM audit_event WHERE opportunity_id = ?", id);
        jdbc.update("DELETE FROM survey_entry WHERE opportunity_id = ?", id);
        jdbc.update("DELETE FROM opportunity WHERE id = ?", id);
        jdbc.update("DELETE FROM profile WHERE account_id = ?", reader);
        jdbc.update("DELETE FROM role_assignment WHERE account_id IN (?, ?)", reader, owner);
        jdbc.update("DELETE FROM account WHERE id IN (?, ?)", reader, owner);
    }

    private ResultActions redirect() throws Exception {
        return mvc.perform(get(PATH, id).cookie(session)).andExpect(header().string("Cache-Control", "no-store"));
    }

    private void expectError(int statusCode, String code) throws Exception {
        var response = redirect().andExpect(status().is(statusCode)).andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.redirectUrl").doesNotExist()).andExpect(jsonPath("$.expiresAt").doesNotExist())
                .andReturn().getResponse();
        assertFalse(response.getContentAsString().contains("example.org"));
        if (statusCode == 403) {
            UUID trace = UUID.fromString(json.readTree(response.getContentAsByteArray()).get("traceId").asText());
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM audit_event WHERE actor_id = ? AND opportunity_id = ? AND request_id = ?
                      AND action = 'SURVEY-02' AND result = 'DENIED' AND reason NOT LIKE '%example.org%'
                    """, Integer.class, reader, id, trace));
        }
    }

    @Test
    void returnsOnlyUrlAndDeadlineForMatchingReaderAndRechecksProfile() throws Exception {
        jdbc.update("""
                UPDATE survey_entry SET audience = '{"grades":["2026"],"majors":["数学","物理"]}' WHERE opportunity_id = ?
                """, id);
        jdbc.update("INSERT INTO profile(account_id, grade, major) VALUES (?, '2026', '数学')", reader);
        mvc.perform(get("/api/v1/opportunities/{id}", id).cookie(session))
                .andExpect(jsonPath("$.surveyEntry").value(true)).andExpect(jsonPath("$.redirectUrl").doesNotExist());
        redirect().andExpect(status().isOk()).andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$.redirectUrl").value(URL))
                .andExpect(jsonPath("$.expiresAt").value(deadline.toString()));
        jdbc.update("UPDATE profile SET grade = '2025' WHERE account_id = ?", reader);
        expectError(403, "FORBIDDEN");
        mvc.perform(get("/api/v1/opportunities/{id}", id).cookie(session)).andExpect(jsonPath("$.surveyEntry").value(false));
    }

    @Test
    void unrestrictedSurveyStillRequiresActiveSessionAndEligibleRole() throws Exception {
        mvc.perform(get(PATH, id)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())", reader);
        redirect().andExpect(status().isOk()).andExpect(jsonPath("$.redirectUrl").value(URL));
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", reader);
        expectError(403, "FORBIDDEN");
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", reader);
        expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void rejectsMissingOrCorruptAudienceAndInvalidProtocol() throws Exception {
        jdbc.update("UPDATE survey_entry SET audience = 'not-json' WHERE opportunity_id = ?", id);
        expectError(403, "FORBIDDEN");
        jdbc.update("UPDATE survey_entry SET audience = '{}', url = 'ftp://example.org/private' WHERE opportunity_id = ?", id);
        expectError(422, "LINK_PROTOCOL_INVALID");
        jdbc.update("UPDATE survey_entry SET url = 'http://example.org/form' WHERE opportunity_id = ?", id);
        redirect().andExpect(status().isOk()).andExpect(jsonPath("$.redirectUrl").value("http://example.org/form"));
        jdbc.update("UPDATE opportunity SET deadline_at = now() WHERE id = ?", id);
        expectError(409, "STATE_CONFLICT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ENDED", "WITHDRAWN"})
    void closedSurveyCannotRedirectEvenWithFutureDeadline(String state) throws Exception {
        jdbc.update("UPDATE opportunity SET status = ? WHERE id = ?", state, id);
        expectError(409, "STATE_CONFLICT");
    }

    @Test
    void hidesUnavailableResources() throws Exception {
        mvc.perform(get(PATH, "bad-id").cookie(session)).andExpect(status().isNotFound());
        mvc.perform(get(PATH, UUID.randomUUID()).cookie(session)).andExpect(status().isNotFound());
        jdbc.update("UPDATE opportunity SET status = 'DRAFT' WHERE id = ?", id);
        expectError(404, "RESOURCE_NOT_FOUND");
        jdbc.update("UPDATE opportunity SET status = 'RECRUITING' WHERE id = ?", id);
        jdbc.update("DELETE FROM survey_entry WHERE opportunity_id = ?", id);
        expectError(404, "RESOURCE_NOT_FOUND");
        jdbc.update("UPDATE opportunity SET kind = 'VOLUNTEER', capacity = 5, application_mode = 'DIRECT' WHERE id = ?", id);
        expectError(404, "RESOURCE_NOT_FOUND");
    }
}
