package org.yanyuan.volunteer.governance;

import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.yanyuan.volunteer.account.dto.PageOfOrganizerApplications;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.QualificationAccess;
import org.yanyuan.volunteer.audit.service.AuditService;
import org.yanyuan.volunteer.governance.controller.OrganizerReviewController;
import org.yanyuan.volunteer.governance.mapper.DecisionRepository;
import org.yanyuan.volunteer.governance.service.OrganizerReviewService;
import org.yanyuan.volunteer.notification.service.OrganizerNotificationService;

@WebMvcTest(OrganizerReviewController.class)
@Import(OrganizerReviewService.class)
class OrganizerReviewControllerTest {
    private static final String PATH = "/api/v1/admin/organizer-applications";
    private final Cookie session = new Cookie("YY_SESSION", "admin");
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean QualificationAccess qualifications;
    @MockitoBean DecisionRepository decisions;
    @MockitoBean AuditService audit;
    @MockitoBean OrganizerNotificationService notifications;

    @Test
    void defaultsReturnEmptyPageWithoutCsrf() throws Exception {
        when(auth.isAdministrator("admin")).thenReturn(true);
        when(qualifications.listApplications(null, 1, 20))
                .thenReturn(new PageOfOrganizerApplications(List.of(), 1, 20, 0, 0));
        mvc.perform(get(PATH).cookie(session))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.items").isArray()).andExpect(jsonPath("$.items").isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"status,UNKNOWN", "status,pending", "page,0", "size,0", "size,21"})
    void invalidFieldsDoNotReachRepository(String name, String value) throws Exception {
        when(auth.isAdministrator("admin")).thenReturn(true);
        mvc.perform(get(PATH).cookie(session).param(name, value))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value(name))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        verifyNoInteractions(qualifications);
    }

    @Test
    void malformedPageIsBadRequest() throws Exception {
        mvc.perform(get(PATH).cookie(session).param("page", "abc"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.field").value("page"));
        verifyNoInteractions(qualifications);
    }

    @Test
    void ordinarySessionCannotQueryEvenWithClaimedRole() throws Exception {
        UUID actor = UUID.randomUUID();
        when(auth.current("user")).thenReturn(new AuthService.CurrentUser(
                actor, null, List.of("PARTICIPANT"), "ACTIVE", false, false, false));
        mvc.perform(get(PATH).cookie(new Cookie("YY_SESSION", "user")).param("role", "ADMIN"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(audit).recordAccessDenied(eq(actor), eq("ROLE-03"), any(UUID.class));
        verifyNoInteractions(qualifications);
    }
}
