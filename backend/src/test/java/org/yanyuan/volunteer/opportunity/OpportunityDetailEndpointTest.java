package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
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
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OpportunityDetailEndpointTest {
    private static final String PATH = "/api/v1/opportunities";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @Autowired ObjectMapper json;
    private final UUID owner = UUID.randomUUID();
    private final UUID reader = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();
    private Cookie session;

    @BeforeEach
    void signIn() {
        jdbc.update("INSERT INTO account(id) VALUES (?), (?)", owner, reader);
        jdbc.update("""
                INSERT INTO role_assignment(account_id, role, effective_at)
                VALUES (?, 'PARTICIPANT', now()), (?, 'ORGANIZER', now()), (?, 'PARTICIPANT', now())
                """, owner, owner, reader);
        session = new Cookie("YY_SESSION", sessions.issue(reader, List.of("PARTICIPANT"), "ACTIVE").token());
    }

    @AfterEach
    void signOut() {
        if (session != null) sessions.revoke(session.getValue());
    }

    private ResultActions detail(UUID opportunityId) throws Exception {
        return mvc.perform(get(PATH + "/{opportunityId}", opportunityId).cookie(session));
    }

    private void activity(String status) {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at,
                                        capacity, occupied, application_mode)
                VALUES (?, ?, 'VOLUNTEER', '志愿活动', '活动说明', ?, now() + interval '1 day', 10, 3, 'DIRECT')
                """, id, owner, status);
    }

    @Test
    void participantFindsPublishedResearchThenReadsAllSlotsAndDisclosureRules() throws Exception {
        var publisher = new Cookie("YY_SESSION", sessions.issue(owner, List.of("PARTICIPANT", "ORGANIZER"), "ACTIVE").token());
        String title = "校园访谈" + id;
        try {
            Cookie csrf = mvc.perform(options(PATH)).andReturn().getResponse().getCookie("XSRF-TOKEN");
            mvc.perform(post(PATH).cookie(publisher, csrf).header("X-XSRF-TOKEN", csrf.getValue())
                    .contentType("application/json").content("""
                        {"type":"RESEARCH","title":"%s","description":"两场访谈","deadline":"2099-04-01T00:00:00Z",
                         "capacity":12,"applicationMode":"REVIEW","candidatePoolEnabled":true,
                         "eligibilityRequirements":"在校生","itemRequirements":"校园卡",
                         "consentNotice":"自愿参与","dataUsage":"统计分析","confidentiality":"匿名汇总",
                         "disclosureFields":["name","grade"],
                         "schedules":[{"startAt":"2099-04-03T08:00:00+08:00","endAt":"2099-04-03T09:30:00+08:00"},
                                      {"startAt":"2099-04-02T00:00:00Z","endAt":"2099-04-02T01:00:00Z","location":"图书馆"}]}
                        """.formatted(title))).andExpect(status().isCreated());
        } finally {
            sessions.revoke(publisher.getValue());
        }
        var listing = mvc.perform(get(PATH).cookie(session).param("keyword", title))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andReturn().getResponse();
        UUID published = UUID.fromString(json.readTree(listing.getContentAsByteArray()).at("/items/0/opportunityId").asText());
        jdbc.update("UPDATE opportunity SET occupied = 4 WHERE id = ?", published);
        jdbc.update("UPDATE template SET version = 2 WHERE opportunity_id = ?", published);
        detail(published).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.opportunityId").value(published.toString()))
                .andExpect(jsonPath("$.title").value(title)).andExpect(jsonPath("$.type").value("RESEARCH"))
                .andExpect(jsonPath("$.description").value("两场访谈")).andExpect(jsonPath("$.status").value("RECRUITING"))
                .andExpect(jsonPath("$.startAt").value("2099-04-02T00:00:00Z"))
                .andExpect(jsonPath("$.endAt").value("2099-04-03T01:30:00Z"))
                .andExpect(jsonPath("$.deadline").value("2099-04-01T00:00:00Z"))
                .andExpect(jsonPath("$.location").value("图书馆")).andExpect(jsonPath("$.schedules.length()").value(2))
                .andExpect(jsonPath("$.schedules[0].durationMinutes").value(60))
                .andExpect(jsonPath("$.schedules[1].durationMinutes").value(90))
                .andExpect(jsonPath("$.capacity").value(12)).andExpect(jsonPath("$.remainingSeats").value(8))
                .andExpect(jsonPath("$.eligibilityRequirements").value("在校生"))
                .andExpect(jsonPath("$.itemRequirements").value("校园卡"))
                .andExpect(jsonPath("$.consentNotice").value("自愿参与"))
                .andExpect(jsonPath("$.dataUsage").value("统计分析"))
                .andExpect(jsonPath("$.confidentiality").value("匿名汇总"))
                .andExpect(jsonPath("$.applicationMode").value("REVIEW"))
                .andExpect(jsonPath("$.candidatePoolEnabled").value(true))
                .andExpect(jsonPath("$.templateVersion").value(2))
                .andExpect(jsonPath("$.disclosureFields").value(org.hamcrest.Matchers.contains("grade", "name")))
                .andExpect(jsonPath("$.surveyEntry").value(false))
                .andExpect(jsonPath("$.ownerId").doesNotExist()).andExpect(jsonPath("$.contact").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECRUITING", "IN_PROGRESS", "ENDED"})
    void expiredLegacyActivityShowsMissingValuesAsNull(String state) throws Exception {
        activity(state);
        jdbc.update("UPDATE opportunity SET deadline_at = now() WHERE id = ?", id);
        var response = detail(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value(state))
                .andExpect(jsonPath("$.viewerCanApply").value(false)).andExpect(jsonPath("$.templateVersion").value(1))
                .andExpect(jsonPath("$.remainingSeats").value(7)).andExpect(jsonPath("$.disclosureFields").isEmpty())
                .andReturn().getResponse();
        var data = json.readTree(response.getContentAsByteArray());
        for (String key : List.of("location", "eligibilityRequirements", "itemRequirements", "consentNotice")) {
            assertTrue(data.path(key).isNull(), key);
        }
    }

    @Test
    void withdrawnLinkOnlyReturnsInactiveInformation() throws Exception {
        activity("WITHDRAWN");
        jdbc.update("INSERT INTO template(opportunity_id, consent_notice) VALUES (?, '隐藏内容')", id);
        detail(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.viewerCanApply").value(false)).andExpect(jsonPath("$.surveyEntry").value(false))
                .andExpect(jsonPath("$.description").doesNotExist()).andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(jsonPath("$.schedules").isEmpty()).andExpect(jsonPath("$.disclosureFields").isEmpty())
                .andExpect(jsonPath("$.consentNotice").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "PENDING_REVIEW", "REJECTED"})
    void hiddenAndMissingActivitiesAreIndistinguishable(String state) throws Exception {
        activity(state);
        for (UUID key : List.of(id, UUID.randomUUID())) {
            detail(key).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty()).andExpect(jsonPath("$.title").doesNotExist());
        }
    }

    @Test
    void noSessionOrBannedAccountCannotReadDetails() throws Exception {
        activity("RECRUITING");
        mvc.perform(get(PATH + "/" + id)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", reader);
        detail(id).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.description").doesNotExist());
        assertTrue(sessions.find(session.getValue()).isEmpty());
    }

    @Test
    void applicationSubmissionDisabledByDefault() throws Exception {
        activity("RECRUITING");
        String path = PATH + "/" + id + "/applications";
        var csrf = mvc.perform(options(path)).andReturn().getResponse().getCookie("XSRF-TOKEN");
        mvc.perform(post(path).cookie(session, csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .header("Idempotency-Key", UUID.randomUUID()).contentType("application/json").content("{}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void unpublishIsDisabledByDefault() throws Exception {
        activity("RECRUITING");
        String path = PATH + "/" + id + "/unpublish";
        var csrf = mvc.perform(options(path)).andReturn().getResponse().getCookie("XSRF-TOKEN");
        mvc.perform(post(path).cookie(session, csrf).header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType("application/json").content("{\"reason\":\"违规\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void withdrawalIsDisabledByDefault() throws Exception {
        activity("RECRUITING");
        String path = PATH + "/" + id + "/withdraw";
        var csrf = mvc.perform(options(path)).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(csrf);
        mvc.perform(post(path).cookie(session, csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        detail(id).andExpect(jsonPath("$.status").value("RECRUITING"));
    }

    private void survey(String audience) {
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, status, deadline_at)
                VALUES (?, ?, 'SURVEY', '问卷', '问卷说明', 'RECRUITING', now() + interval '1 day')
                """, id, owner);
        jdbc.update("INSERT INTO survey_entry(opportunity_id, url, audience) VALUES (?, 'https://example.org/private', ?)",
                id, audience);
    }

    private void assertEntry(boolean visible) throws Exception {
        var response = detail(id).andExpect(status().isOk()).andExpect(jsonPath("$.surveyEntry").value(visible))
                .andExpect(jsonPath("$.viewerCanApply").value(false)).andExpect(jsonPath("$.disclosureFields").isEmpty())
                .andExpect(jsonPath("$.capacity").isEmpty()).andExpect(jsonPath("$.remainingSeats").isEmpty())
                .andExpect(jsonPath("$.surveyUrl").doesNotExist()).andExpect(jsonPath("$.redirectUrl").doesNotExist())
                .andExpect(jsonPath("$.audience").doesNotExist()).andReturn().getResponse();
        assertFalse(response.getContentAsString().contains("example.org"));
    }

    @Test
    void surveyNeedsBothGradeAndMajorWhenRestricted() throws Exception {
        survey("{\"grades\":[\"2026\",\"2027\"],\"majors\":[\"数学\"]}");
        assertEntry(false);
        jdbc.update("INSERT INTO profile(account_id, grade, major) VALUES (?, '2026', '物理')", reader);
        assertEntry(false);
        jdbc.update("UPDATE profile SET major = '数学' WHERE account_id = ?", reader);
        assertEntry(true);
        jdbc.update("UPDATE opportunity SET deadline_at = now() WHERE id = ?", id);
        assertEntry(false);
    }

    @Test
    void unrestrictedSurveyNeedsValidProtocolAndActiveStatus() throws Exception {
        survey("{}");
        assertEntry(true);
        jdbc.update("UPDATE survey_entry SET url = 'ftp://example.org/private' WHERE opportunity_id = ?", id);
        assertEntry(false);
        jdbc.update("UPDATE survey_entry SET url = 'http://example.org/private' WHERE opportunity_id = ?", id);
        assertEntry(true);
        jdbc.update("UPDATE opportunity SET status = 'ENDED' WHERE id = ?", id);
        assertEntry(false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "{\"grade\":[\"2026\"]}", "{\"grades\":null}", "{\"majors\":[1]}"})
    void invalidAudienceNeverMakesSurveyPublic(String audience) throws Exception {
        survey(audience);
        assertEntry(false);
    }
}
