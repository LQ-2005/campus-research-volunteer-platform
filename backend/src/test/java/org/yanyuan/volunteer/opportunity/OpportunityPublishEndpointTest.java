package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.opportunity.mapper.ScheduleRepository;
import org.yanyuan.volunteer.opportunity.mapper.SurveyEntryRepository;

@SpringBootTest(properties = "app.opportunity.update-enabled=true")
@AutoConfigureMockMvc
class OpportunityPublishEndpointTest {
    private static final String PATH = "/api/v1/opportunities";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired SessionStore sessions;
    @MockitoSpyBean ScheduleRepository schedules;
    @MockitoSpyBean SurveyEntryRepository surveys;
    private static final String SURVEYS = PATH + "/surveys";
    private final UUID owner = UUID.randomUUID();
    private final Instant start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    private Cookie session, csrf;
    private ObjectNode body;

    @BeforeEach
    void signIn() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", owner);
        session = new Cookie("YY_SESSION", sessions.issue(owner, List.of("PARTICIPANT"), "ACTIVE").token());
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())", owner);
        csrf = mvc.perform(options(PATH)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        body = json.createObjectNode().put("type", "VOLUNTEER").put("title", "  校园服务  ")
                .put("description", "图书整理").put("capacity", 8).put("applicationMode", "DIRECT")
                .put("deadline", start.toString());
        body.putArray("schedules").addObject().put("startAt", start.toString())
                .put("endAt", start.plusSeconds(3600).toString()).put("location", "图书馆");
    }

    // 使用已提交的账号验证独立审计与事务回滚，只清理本次生成的数据。
    @AfterEach
    void cleanup() {
        if (session != null) sessions.revoke(session.getValue());
        String owned = " WHERE opportunity_id IN (SELECT id FROM opportunity WHERE owner_id = ?)";
        jdbc.update("DELETE FROM survey_entry" + owned, owner);
        jdbc.update("DELETE FROM template_field" + owned, owner);
        jdbc.update("DELETE FROM template" + owned, owner);
        jdbc.update("DELETE FROM schedule" + owned, owner);
        jdbc.update("DELETE FROM audit_event WHERE actor_id = ?", owner);
        jdbc.update("DELETE FROM opportunity WHERE owner_id = ?", owner);
        jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", owner);
        jdbc.update("DELETE FROM account WHERE id = ?", owner);
    }

    private ObjectNode survey() {
        var request = json.createObjectNode().put("title", " 学习习惯调查 ").put("deadline", start.toString())
                .put("surveyUrl", "https://example.org/forms/1");
        request.putObject("audience");
        return request;
    }

    private MockHttpServletRequestBuilder submitSurvey(ObjectNode request) {
        return post(SURVEYS).contentType("application/json").content(request.toString())
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    @Test
    void publishesConfirmedSurveyWithoutOfflineRegistrationOrLinkDisclosure() throws Exception {
        var request = survey().put("confirmAllAudience", true).put("capacity", 100).put("answers", "private");
        var response = mvc.perform(submitSurvey(request).cookie(session)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.title").value("学习习惯调查")).andExpect(jsonPath("$.type").value("SURVEY"))
                .andExpect(jsonPath("$.status").value("RECRUITING")).andExpect(jsonPath("$.schedules").isEmpty())
                .andExpect(jsonPath("$.surveyEntry").value(true)).andExpect(jsonPath("$.viewerCanApply").value(false))
                .andExpect(jsonPath("$.surveyUrl").doesNotExist()).andExpect(jsonPath("$.audience").doesNotExist())
                .andExpect(jsonPath("$.answers").doesNotExist()).andReturn().getResponse();
        var id = UUID.fromString(json.readTree(response.getContentAsByteArray()).get("opportunityId").asText());
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM opportunity o JOIN survey_entry e ON e.opportunity_id = o.id
                JOIN template t ON t.opportunity_id = o.id
                WHERE o.id = ? AND o.owner_id = ? AND o.capacity IS NULL AND o.application_mode IS NULL
                  AND o.occupied = 0 AND e.url = ? AND e.audience = '{}' AND t.version = 1
                  AND NOT EXISTS (SELECT 1 FROM schedule WHERE opportunity_id = o.id)
                """, Integer.class, id, owner, request.get("surveyUrl").asText()));
        mvc.perform(get(PATH + "/" + id).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.surveyEntry").value(true)).andExpect(jsonPath("$.surveyUrl").doesNotExist());
    }

    @Test
    void scopedSurveyDoesNotGrantPublisherAnAudienceBypass() throws Exception {
        var request = survey().put("surveyUrl", "http://example.org/form");
        request.withObject("/audience").putArray("grades").add("2026");
        mvc.perform(submitSurvey(request).cookie(session)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.surveyEntry").value(false));
    }

    private void invalidSurvey(ObjectNode request, String field) throws Exception {
        mvc.perform(submitSurvey(request).cookie(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID")).andExpect(jsonPath("$.field").value(field));
        noActivity();
    }

    @Test
    void validatesSurveyFieldsAndExplicitAllAudienceConsent() throws Exception {
        invalidSurvey(survey(), "confirmAllAudience");
        var request = survey().put("confirmAllAudience", false);
        request.withObject("/audience").putArray("majors");
        invalidSurvey(request, "confirmAllAudience");
        request.put("confirmAllAudience", true).remove("audience");
        invalidSurvey(request, "audience");
        request.putObject("audience").putArray("grades").add(" ");
        invalidSurvey(request, "audience");
        request.putObject("audience").putArray("grade").add("2026");
        invalidSurvey(request, "audience");
        invalidSurvey(survey().put("title", " "), "title");
        invalidSurvey(survey().put("deadline", "2020-01-01T00:00:00Z"), "deadline");
        invalidSurvey(survey().put("surveyUrl", "https://example.org/" + "a".repeat(2048)), "surveyUrl");
        mvc.perform(submitSurvey(survey().put("confirmAllAudience", "true")).cookie(session))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://example.org/form", "javascript:alert(1)", "https:///form", "https://bad host"})
    void rejectsInvalidSurveyLinks(String url) throws Exception {
        mvc.perform(submitSurvey(survey().put("surveyUrl", url).put("confirmAllAudience", true)).cookie(session))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("LINK_PROTOCOL_INVALID"));
        noActivity();
    }

    @Test
    void surveyRequiresCsrfSessionAndActiveOrganizer() throws Exception {
        var request = survey().put("confirmAllAudience", true);
        mvc.perform(post(SURVEYS).cookie(session).contentType("application/json").content(request.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(submitSurvey(request)).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ORGANIZER'", owner);
        var response = mvc.perform(submitSurvey(request).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN")).andReturn().getResponse();
        var trace = UUID.fromString(json.readTree(response.getContentAsByteArray()).get("traceId").asText());
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM audit_event WHERE actor_id = ? AND request_id = ?
                  AND action = 'SURVEY-01' AND result = 'DENIED'
                """, Integer.class, owner, trace));
        noActivity();
    }

    @Test
    void surveyEntryFailureRollsBackActivityAndTemplate() throws Exception {
        doThrow(new IllegalStateException("test")).when(surveys).save(any(), anyString(), anyString());
        mvc.perform(submitSurvey(survey().put("confirmAllAudience", true)).cookie(session))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        noActivity();
    }

    private MockHttpServletRequestBuilder publish() {
        return post(PATH).contentType("application/json").content(body.toString())
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private UUID publishForUpdate() throws Exception {
        body.putArray("disclosureFields").add("grade").add("name");
        var response = mvc.perform(publish().cookie(session)).andExpect(status().isCreated()).andReturn().getResponse();
        return UUID.fromString(json.readTree(response.getContentAsByteArray()).get("opportunityId").asText());
    }

    private MockHttpServletRequestBuilder update(UUID id, String changes) {
        return patch(PATH + "/" + id).contentType("application/json").content(changes)
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    @Test
    void patchPreservesOmittedFieldsAndValidatesMergedSchedule() throws Exception {
        UUID id = publishForUpdate();
        var deadline = start.minusSeconds(7200);
        mvc.perform(update(id, json.createObjectNode().put("deadline", deadline.toString()).toString()).cookie(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deadline").value(deadline.toString()))
                .andExpect(jsonPath("$.capacity").value(8)).andExpect(jsonPath("$.title").value("校园服务"))
                .andExpect(jsonPath("$.schedules[0].location").value("图书馆"));
        var changes = json.createObjectNode().put("description", "调整时间");
        var slot = changes.putArray("schedules").addObject().put("startAt", deadline.minusSeconds(1).toString())
                .put("endAt", start.toString());
        mvc.perform(update(id, changes.toString()).cookie(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TIME_RANGE_INVALID"));
        slot.put("startAt", deadline.toString());
        mvc.perform(update(id, changes.toString()).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.startAt").value(deadline.toString()))
                .andExpect(jsonPath("$.schedules[0].durationMinutes").value(120));
        mvc.perform(update(id, "{\"deadline\":\"2020-01-01T00:00:00Z\"}").cookie(session))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIME_RANGE_INVALID"));
    }

    @Test
    void updateProtectsOccupiedSeatsAndStartedActivities() throws Exception {
        UUID id = publishForUpdate();
        jdbc.update("UPDATE opportunity SET occupied = 3 WHERE id = ?", id);
        mvc.perform(update(id, "{\"capacity\":2}").cookie(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        mvc.perform(update(id, "{\"capacity\":3}").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingSeats").value(0));
        jdbc.update("UPDATE schedule SET starts_at = now() WHERE opportunity_id = ?", id);
        mvc.perform(update(id, "{\"capacity\":4}").cookie(session)).andExpect(status().isConflict());
    }

    @Test
    void disclosureExpansionDefersEntirePatchAndNarrowingIncrementsVersion() throws Exception {
        UUID id = publishForUpdate();
        mvc.perform(update(id, """
                {"title":"不能提前生效","disclosureFields":["phone"]}
                """).cookie(session)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.reviewRequired").value(true)).andExpect(jsonPath("$.templateVersion").value(1));
        mvc.perform(update(id, """
                {"disclosureFields":["grade"],"candidatePoolEnabled":true,"applicationMode":"REVIEW"}
                """).cookie(session)).andExpect(status().isOk()).andExpect(jsonPath("$.templateVersion").value(2))
                .andExpect(jsonPath("$.title").value("校园服务")).andExpect(jsonPath("$.applicationMode").value("REVIEW"))
                .andExpect(jsonPath("$.candidatePoolEnabled").value(true))
                .andExpect(jsonPath("$.disclosureFields.length()").value(1));
        mvc.perform(update(id, "{\"disclosureFields\":[]}").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.templateVersion").value(3)).andExpect(jsonPath("$.disclosureFields").isEmpty());
    }

    @Test
    void updateRequiresCsrfSessionAndOwnership() throws Exception {
        UUID id = publishForUpdate();
        String changes = "{\"capacity\":7}";
        mvc.perform(patch(PATH + "/" + id).cookie(session).contentType("application/json").content(changes))
                .andExpect(status().isForbidden());
        mvc.perform(update(id, changes)).andExpect(status().isUnauthorized());
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", other);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ORGANIZER', now())", other);
        Cookie otherSession = new Cookie("YY_SESSION", sessions.issue(other, List.of("ORGANIZER"), "ACTIVE").token());
        try {
            mvc.perform(update(id, changes).cookie(otherSession)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM audit_event WHERE action = 'OPP-04' AND actor_id = ? AND opportunity_id = ?
                    """, Integer.class, other, id));
        } finally {
            sessions.revoke(otherSession.getValue());
            jdbc.update("DELETE FROM audit_event WHERE actor_id = ?", other);
            jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", other);
            jdbc.update("DELETE FROM account WHERE id = ?", other);
        }
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ORGANIZER'", owner);
        mvc.perform(update(id, changes).cookie(session)).andExpect(status().isForbidden());
    }

    @Test
    void updateRollsBackOnScheduleFailure() throws Exception {
        UUID id = publishForUpdate();
        doThrow(new IllegalStateException("test")).when(schedules).saveAll(any(), anyList());
        var changes = json.createObjectNode().put("capacity", 2);
        changes.putArray("schedules").addObject().put("startAt", start.toString())
                .put("endAt", start.plusSeconds(7200).toString());
        mvc.perform(update(id, changes.toString()).cookie(session)).andExpect(status().isInternalServerError());
        mvc.perform(get(PATH + "/" + id).cookie(session)).andExpect(jsonPath("$.capacity").value(8))
                .andExpect(jsonPath("$.schedules[0].durationMinutes").value(60));
    }

    private void noActivity() {
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM opportunity WHERE owner_id = ?", Integer.class, owner));
    }

    private void invalid(String field, String code) throws Exception {
        mvc.perform(publish().cookie(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.field").value(field))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        noActivity();
    }

    @Test
    void approvedApplicantPublishesWithOriginalSession() throws Exception {
        jdbc.update("DELETE FROM role_assignment WHERE account_id = ? AND role = 'ORGANIZER'", owner);
        UUID operator = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", operator);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", operator);
        Cookie admin = new Cookie("YY_SESSION", sessions.issue(operator, List.of("ADMIN"), "ACTIVE").token());
        try {
            var submitted = mvc.perform(post("/api/v1/me/organizer-application").cookie(session, csrf)
                            .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json")
                            .content("{\"statement\":\"组织校园志愿活动\"}"))
                    .andExpect(status().isCreated()).andReturn().getResponse();
            String id = json.readTree(submitted.getContentAsByteArray()).get("applicationId").asText();
            mvc.perform(publish().cookie(session)).andExpect(status().isForbidden());
            noActivity();
            String decision = "/api/v1/admin/organizer-applications/" + id + "/decision";
            Cookie adminCsrf = mvc.perform(options(decision)).andReturn().getResponse().getCookie("XSRF-TOKEN");
            mvc.perform(post(decision).cookie(admin, adminCsrf).header("X-XSRF-TOKEN", adminCsrf.getValue())
                            .contentType("application/json").content("{\"decision\":\"APPROVE\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
            mvc.perform(publish().cookie(session)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("RECRUITING"));
        } finally {
            sessions.revoke(admin.getValue());
            jdbc.update("DELETE FROM audit_event WHERE actor_id = ?", operator);
            jdbc.update("DELETE FROM decision WHERE operator_id = ?", operator);
            jdbc.update("DELETE FROM organizer_request WHERE applicant_id = ?", owner);
            jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", operator);
            jdbc.update("DELETE FROM account WHERE id = ?", operator);
        }
    }

    @Test
    void volunteerUsesLiveRoleAndServerControlledValues() throws Exception {
        body.put("ownerId", UUID.randomUUID().toString()).put("occupied", 7).put("status", "DRAFT")
                .put("templateVersion", 8).put("reviewRequired", true);
        var response = mvc.perform(publish().cookie(session)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.title").value("校园服务"))
                .andExpect(jsonPath("$.status").value("RECRUITING"))
                .andExpect(jsonPath("$.remainingSeats").value(8))
                .andExpect(jsonPath("$.deadline").value(start.toString()))
                .andExpect(jsonPath("$.schedules[0].durationMinutes").value(60))
                .andExpect(jsonPath("$.candidatePoolEnabled").value(false))
                .andExpect(jsonPath("$.surveyEntry").value(false))
                .andExpect(jsonPath("$.templateVersion").value(1))
                .andExpect(jsonPath("$.reviewRequired").value(false))
                .andExpect(jsonPath("$.disclosureFields").isEmpty())
                .andExpect(jsonPath("$.ownerId").doesNotExist())
                .andReturn().getResponse();
        UUID id = UUID.fromString(json.readTree(response.getContentAsByteArray()).get("opportunityId").asText());
        assertEquals(owner, jdbc.queryForObject("""
                SELECT o.owner_id FROM opportunity o JOIN template t ON t.opportunity_id = o.id
                WHERE o.id = ? AND o.occupied = 0 AND o.status = 'RECRUITING' AND o.application_mode = 'DIRECT'
                    AND t.version = 1 AND NOT t.candidate_pool
                """, UUID.class, id));
    }

    @Test
    void researchPersistsTemplateAndSharesCapacityAcrossUnsortedSlots() throws Exception {
        body.put("type", "RESEARCH").put("applicationMode", "REVIEW").put("candidatePoolEnabled", true)
                .put("consentNotice", "自愿参加").put("dataUsage", "统计分析").put("confidentiality", "匿名保存")
                .put("eligibilityRequirements", "在校生").put("itemRequirements", "校园卡");
        body.putArray("disclosureFields").add("name").add("grade");
        body.withArray("schedules").insertObject(0).put("startAt", start.plusSeconds(3600).toString())
                .put("endAt", start.plusSeconds(5400).toString());
        mvc.perform(publish().cookie(session)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.schedules.length()").value(2))
                .andExpect(jsonPath("$.startAt").value(start.toString()))
                .andExpect(jsonPath("$.endAt").value(start.plusSeconds(5400).toString()))
                .andExpect(jsonPath("$.location").value("图书馆"))
                .andExpect(jsonPath("$.remainingSeats").value(8))
                .andExpect(jsonPath("$.disclosureFields[1]").value("grade"));
        UUID id = jdbc.queryForObject("""
                SELECT o.id FROM opportunity o JOIN template t ON t.opportunity_id = o.id
                WHERE o.owner_id = ? AND o.eligibility = '在校生' AND o.materials = '校园卡'
                    AND o.capacity = 8 AND t.candidate_pool AND t.consent_notice = '自愿参加'
                    AND t.data_use_notice = '统计分析' AND t.confidentiality_notice = '匿名保存'
                """, UUID.class, owner);
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM schedule WHERE opportunity_id = ?", Integer.class, id));
        assertEquals(3, jdbc.queryForObject("""
                SELECT count(*) FROM template_field WHERE opportunity_id = ? AND purpose = 'PUBLISH' AND required
                    AND field_code IN ('consentNotice', 'dataUsage', 'confidentiality')
                """, Integer.class, id));
        assertEquals(List.of("grade", "name"), jdbc.queryForList("""
                SELECT field_code FROM template_field WHERE opportunity_id = ? AND purpose = 'DISCLOSE' ORDER BY field_code
                """, String.class, id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"type", "title", "description", "capacity", "applicationMode", "deadline", "schedules",
            "consentNotice", "dataUsage", "confidentiality"})
    void missingRequiredFieldIsIdentified(String field) throws Exception {
        body.put("type", "RESEARCH").put("consentNotice", "自愿参加").put("dataUsage", "研究").put("confidentiality", "匿名");
        body.remove(field);
        invalid(field, "FIELD_INVALID");
    }

    @Test
    void invalidValuesAndEmptySchedulesAreRejected() throws Exception {
        body.put("type", "SURVEY");
        invalid("type", "FIELD_INVALID");
        body.put("type", "VOLUNTEER").put("title", "甲".repeat(121));
        invalid("title", "FIELD_INVALID");
        body.put("title", "志愿").put("applicationMode", "AUTO");
        invalid("applicationMode", "FIELD_INVALID");
        body.put("applicationMode", "REVIEW").put("capacity", 0);
        invalid("capacity", "FIELD_INVALID");
        body.put("capacity", 1).putArray("schedules");
        invalid("schedules", "FIELD_INVALID");
    }

    @Test
    void deadlineMustBeFutureAndNoLaterThanEarliestStart() throws Exception {
        body.put("deadline", Instant.now().minusSeconds(1).toString());
        invalid("deadline", "TIME_RANGE_INVALID");
        body.put("deadline", start.minusSeconds(1).toString());
        body.withArray("schedules").addObject().put("startAt", start.minusSeconds(7200).toString())
                .put("endAt", start.minusSeconds(3600).toString());
        invalid("deadline", "TIME_RANGE_INVALID");
    }

    @Test
    void missingReversedEqualAndDuplicateTimesAreRejected() throws Exception {
        var slot = (ObjectNode) body.get("schedules").get(0);
        slot.remove("endAt");
        invalid("schedules[0].endAt", "FIELD_INVALID");
        slot.put("endAt", start.minusSeconds(1).toString());
        invalid("schedules[0].endAt", "TIME_RANGE_INVALID");
        slot.put("endAt", start.toString());
        invalid("schedules[0].endAt", "TIME_RANGE_INVALID");
        slot.put("endAt", start.plusSeconds(3600).toString());
        body.withArray("schedules").add(slot.deepCopy());
        invalid("schedules", "TIME_RANGE_INVALID");
    }

    @Test
    void malformedJsonTypesAreNotCoerced() throws Exception {
        body.put("capacity", "7");
        mvc.perform(publish().cookie(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        body.put("capacity", 7).put("deadline", "2030-01-01T10:00:00");
        mvc.perform(publish().cookie(session)).andExpect(status().isBadRequest());
        noActivity();
    }

    @Test
    void csrfAndActiveSessionAreRequired() throws Exception {
        mvc.perform(post(PATH).cookie(session).contentType("application/json").content(body.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(publish()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", owner);
        mvc.perform(publish().cookie(session)).andExpect(status().isUnauthorized());
        assertTrue(sessions.find(session.getValue()).isEmpty());
        noActivity();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PARTICIPANT", "REVOKED", "ADMIN"})
    void forbiddenPublishLeavesIndependentAuditOnly(String role) throws Exception {
        switch (role) {
            case "ADMIN" -> jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", owner);
            case "REVOKED" -> jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ORGANIZER'", owner);
            default -> jdbc.update("DELETE FROM role_assignment WHERE account_id = ? AND role = 'ORGANIZER'", owner);
        }
        var response = mvc.perform(publish().cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN")).andReturn().getResponse();
        String trace = json.readTree(response.getContentAsByteArray()).get("traceId").asText();
        assertEquals(trace, jdbc.queryForObject("""
                SELECT request_id::text FROM audit_event WHERE actor_id = ? AND action = 'OPP-03' AND result = 'DENIED'
                """, String.class, owner));
        noActivity();
    }

    @Test
    void failedScheduleWriteRollsBackActivityAndTemplate() throws Exception {
        doThrow(new IllegalStateException("test")).when(schedules).saveAll(any(), anyList());
        mvc.perform(publish().cookie(session)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        noActivity();
    }
}
