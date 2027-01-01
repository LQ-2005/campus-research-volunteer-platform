package org.yanyuan.volunteer.account;

import org.yanyuan.volunteer.audit.service.AuditService;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.controller.OrganizerApplicationController;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;
import org.yanyuan.volunteer.account.mapper.AccountRepository;
import org.yanyuan.volunteer.account.mapper.OrganizerRequestRepository;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.OrganizerQualificationService;
import org.yanyuan.volunteer.account.service.ReviewConclusions;

@WebMvcTest(OrganizerApplicationController.class)
@Import({RegistrationConfig.class, OrganizerQualificationService.class})
class OrganizerApplicationControllerTest {
    private static final String PATH = "/api/v1/me/organizer-application";
    private static final String BODY = "{\"statement\":\"组织校园志愿活动\"}";
    private final UUID accountId = UUID.randomUUID();
    private final Cookie session = new Cookie("YY_SESSION", "session");
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean AuditService audit;
    @MockitoBean OrganizerRequestRepository requests;
    @MockitoBean AccountRepository accounts;
    @MockitoBean ReviewConclusions conclusions;
    private Cookie csrf;

    @BeforeEach
    void setup() throws Exception {
        csrf = mvc.perform(options(PATH)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        roles("PARTICIPANT");
        when(conclusions.attach(anyList())).thenAnswer(call -> call.getArgument(0));
    }

    private void roles(String... roles) {
        when(auth.current("session")).thenReturn(new AuthService.CurrentUser(
                accountId, null, List.of(roles), "ACTIVE", false, false, false));
    }

    private MockHttpServletRequestBuilder submit(String body) {
        return post(PATH).contentType("application/json").content(body)
                .cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    @Test
    void latestRequiresParticipantSession() throws Exception {
        when(auth.current(null)).thenThrow(new AuthService.UnauthenticatedException());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        roles("PARTICIPANT", "ADMIN");
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(requests);
    }

    @Test
    void approvedParticipantCanStillReadOwnApplication() throws Exception {
        roles("PARTICIPANT", "ORGANIZER");
        UUID id = UUID.randomUUID();
        Instant reviewed = Instant.parse("2026-12-01T08:00:00Z");
        when(requests.findLatest(accountId)).thenReturn(Optional.of(new OrganizerApplication(
                id, accountId, "APPROVED", "组织志愿活动", "审核通过", reviewed.minusSeconds(30), reviewed)));
        mvc.perform(get(PATH).cookie(session))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.applicationId").value(id.toString()))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewConclusion").value("审核通过"))
                .andExpect(jsonPath("$.reviewedAt").value(reviewed.toString()));
    }

    @Test
    void onlySessionAccountAndStatementAreUsed() throws Exception {
        UUID id = UUID.randomUUID();
        when(requests.save(accountId, "校园志愿服务")).thenReturn(Optional.of(new OrganizerApplication(
                id, accountId, "PENDING", "校园志愿服务", null, Instant.now(), null)));
        mvc.perform(submit("""
                {"statement":"  校园志愿服务  ","accountId":"%s","status":"APPROVED"}
                """.formatted(UUID.randomUUID())).cookie(session))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.applicationId").value(id.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.statement").value("校园志愿服务"))
                .andExpect(jsonPath("$.submittedAt").isString())
                .andExpect(jsonPath("$.reviewConclusion").isEmpty())
                .andExpect(jsonPath("$.reviewedAt").isEmpty());
    }

    @Test
    void missingOrWrongCsrfStopsBeforeAuthentication() throws Exception {
        mvc.perform(post(PATH).contentType("application/json").content(BODY).cookie(session))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH).contentType("application/json").content(BODY).cookie(session, csrf)
                .header("X-XSRF-TOKEN", "wrong")).andExpect(status().isForbidden());
        verifyNoInteractions(auth, requests);
    }

    @Test
    void missingSessionOrIneligibleRoleCannotApply() throws Exception {
        when(auth.current(null)).thenThrow(new AuthService.UnauthenticatedException());
        mvc.perform(submit(BODY)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        roles("ADMIN");
        mvc.perform(submit(BODY).cookie(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        roles("PARTICIPANT", "ORGANIZER");
        mvc.perform(submit(BODY).cookie(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        verifyNoInteractions(requests);
    }

    @Test
    void invalidStatementNeverWritesAnApplication() throws Exception {
        for (String body : List.of("{}", "{\"statement\":null}", "{\"statement\":\"   \"}",
                "{\"statement\":\"" + "甲".repeat(501) + "\"}")) {
            mvc.perform(submit(body).cookie(session)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                    .andExpect(jsonPath("$.field").value("statement"));
        }
        mvc.perform(submit("{\"statement\":123}").cookie(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        verifyNoInteractions(requests);
    }

    @Test
    void acceptsFiveHundredCodePointsAndMapsPendingConflict() throws Exception {
        String statement = "志".repeat(499) + "🌱";
        when(requests.save(accountId, statement)).thenReturn(Optional.empty());
        mvc.perform(submit("{\"statement\":\"" + statement + "\"}").cookie(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        verify(requests).save(accountId, statement);
    }
}
