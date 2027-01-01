package org.yanyuan.volunteer.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TemplateEndpointTest {
    private static final String PATH = "/api/v1/opportunity-templates/{type}";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @Autowired ObjectMapper json;
    private final UUID account = UUID.randomUUID();
    private Cookie session;

    @BeforeEach
    void signIn() {
        jdbc.update("INSERT INTO account(id) VALUES (?)", account);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", account);
        session = new Cookie("YY_SESSION", sessions.issue(account, List.of("PARTICIPANT"), "ACTIVE").token());
    }

    @AfterEach
    void signOut() {
        sessions.revoke(session.getValue());
    }

    private Map<String, JsonNode> fields(String type) throws Exception {
        var response = mvc.perform(get(PATH, type).cookie(session))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.requiresConsentNotice").value(type.equals("RESEARCH")))
                .andExpect(jsonPath("$.candidatePoolDefault").value(false))
                .andExpect(jsonPath("$.applicationModeDefault").value("REVIEW"))
                .andExpect(jsonPath("$.fields").isArray())
                .andExpect(jsonPath("$.opportunityId").doesNotExist())
                .andReturn().getResponse();
        Map<String, JsonNode> fields = new HashMap<>();
        for (JsonNode field : json.readTree(response.getContentAsByteArray()).get("fields")) {
            String key = field.path("key").asText();
            assertFalse(key.isBlank());
            assertNull(fields.put(key, field), key);
            assertFalse(field.path("label").asText().isBlank());
            assertTrue(List.of("STRING", "TEXT", "DATE", "NUMBER", "ENUM", "BOOLEAN")
                    .contains(field.path("dataType").asText()));
            assertTrue(field.path("required").isBoolean());
            assertTrue(field.path("visibleToOrganizer").isBoolean());
            assertTrue(field.path("options").isArray());
        }
        return fields;
    }

    @ParameterizedTest
    @ValueSource(strings = {"RESEARCH", "VOLUNTEER"})
    void activityTemplateIsAvailableToParticipants(String type) throws Exception {
        var fields = fields(type);
        for (String key : List.of("title", "description", "deadline", "schedules", "capacity", "applicationMode")) {
            assertTrue(fields.get(key).get("required").asBoolean(), key);
        }
        assertEquals("BOOLEAN", fields.get("candidatePoolEnabled").get("dataType").asText());
        assertEquals(json.readTree("[\"DIRECT\",\"REVIEW\"]"), fields.get("applicationMode").get("options"));
        for (String key : List.of("consentNotice", "dataUsage", "confidentiality")) {
            if (type.equals("RESEARCH")) assertTrue(fields.get(key).get("required").asBoolean(), key);
            else assertFalse(fields.containsKey(key), key);
        }
        assertFalse(fields.containsKey("surveyUrl"));
    }

    @Test
    void surveyHasAudienceAndUrlWithoutRegistrationControls() throws Exception {
        var fields = fields("SURVEY");
        for (String key : List.of("title", "deadline", "surveyUrl", "audience")) {
            assertTrue(fields.get(key).get("required").asBoolean(), key);
        }
        assertFalse(fields.get("description").get("required").asBoolean());
        assertEquals("BOOLEAN", fields.get("confirmAllAudience").get("dataType").asText());
        for (String key : List.of("capacity", "schedules", "applicationMode", "candidatePoolEnabled", "consentNotice")) {
            assertFalse(fields.containsKey(key), key);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OTHER", "research"})
    void invalidTypeUsesFieldError(String type) throws Exception {
        mvc.perform(get(PATH, type).cookie(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID")).andExpect(jsonPath("$.field").value("type"))
                .andExpect(jsonPath("$.traceId").isNotEmpty()).andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void authenticationPrecedesTypeValidationAndChecksLiveAccount() throws Exception {
        mvc.perform(get(PATH, "OTHER")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", account);
        mvc.perform(get(PATH, "SURVEY").cookie(session)).andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertTrue(sessions.find(session.getValue()).isEmpty());
    }
}
