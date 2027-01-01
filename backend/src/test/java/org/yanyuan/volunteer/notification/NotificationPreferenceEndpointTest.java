package org.yanyuan.volunteer.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = "app.notification.preferences-enabled=true")
@AutoConfigureMockMvc
@Transactional
class NotificationPreferenceEndpointTest {
    private static final String PATH = "/api/v1/me/notification-preferences";
    private static final String ON = "{\"mailEnabled\":true}";
    private static final String OFF = "{\"mailEnabled\":false}";
    private final UUID id = UUID.randomUUID();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    private Cookie session;
    private Cookie csrf;

    @BeforeEach
    void signIn() throws Exception {
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'PARTICIPANT', now())", id);
        session = new Cookie("YY_SESSION", sessions.issue(id, List.of("PARTICIPANT"), "ACTIVE").token());
        csrf = mvc.perform(options(PATH)).andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    @AfterEach
    void logout() {
        if (session != null) sessions.revoke(session.getValue());
    }

    @Test
    void unverifiedAccountCannotEnable() throws Exception {
        mvc.perform(save(ON).cookie(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(header().string("Cache-Control", "no-store"));
        assertMe(false, false);
    }

    @Test
    void clientSuppliedAddressAndVerificationFlagCannotBypassVerification() throws Exception {
        mvc.perform(save("""
                {"mailEnabled":true,"mailAddress":"someone@example.org","emailVerified":true}
                """).cookie(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
        assertMe(false, false);
        assertNull(jdbc.queryForObject("SELECT notification_email_enc FROM account WHERE id = ?", byte[].class, id));
    }

    @Test
    void unverifiedAccountCanDisable() throws Exception {
        jdbc.update("UPDATE account SET mail_enabled = true WHERE id = ?", id);
        mvc.perform(save(OFF).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.mailEnabled").value(false))
                .andExpect(jsonPath("$.emailVerified").value(false));
        assertMe(false, false);
    }

    @Test
    void verifiedAccountCanToggleOnlyItsOwnFlagAndReadItBack() throws Exception {
        verifyEmail();
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", other);
        mvc.perform(save(ON).cookie(session).param("accountId", other.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"mailEnabled":true,"emailVerified":true,"mailAddress":null}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        assertMe(true, true);
        assertFalse(jdbc.queryForObject("SELECT mail_enabled FROM account WHERE id = ?", Boolean.class, other));
        mvc.perform(save(OFF).cookie(session)).andExpect(status().isOk());
        assertMe(false, true);
        assertArrayEquals(new byte[]{1}, jdbc.queryForObject(
                "SELECT notification_email_enc FROM account WHERE id = ?", byte[].class, id));
    }

    @Test
    void missingOrWrongCsrfNeverChangesPreference() throws Exception {
        verifyEmail();
        mvc.perform(put(PATH).cookie(session).contentType("application/json").content(ON))
                .andExpect(status().isForbidden());
        mvc.perform(put(PATH).cookie(session, csrf).header("X-XSRF-TOKEN", "wrong")
                .contentType("application/json").content(ON)).andExpect(status().isForbidden());
        assertMe(false, true);
    }

    @Test
    void validCsrfWithoutValidSessionReturns401() throws Exception {
        verifyEmail();
        mvc.perform(save(ON)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(save(ON).cookie(new Cookie("YY_SESSION", "unknown"))).andExpect(status().isUnauthorized());
        assertMe(false, true);
    }

    @Test
    void invalidFieldsCannotSilentlyDisableMail() throws Exception {
        jdbc.update("UPDATE account SET mail_enabled = true WHERE id = ?", id);
        for (String json : List.of("{}", "{\"mailEnabled\":null}", "{\"mailEnabled\":false,\"mailAddress\":\"bad\"}")) {
            mvc.perform(save(json).cookie(session)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("FIELD_INVALID"));
        }
        mvc.perform(save("{\"mailEnabled\":\"false\"}").cookie(session)).andExpect(status().isBadRequest());
        assertMe(true, false);
    }

    private void verifyEmail() {
        jdbc.update("UPDATE account SET notification_email_enc = ?, email_verified_at = now() WHERE id = ?",
                new byte[]{1}, id);
    }

    private MockHttpServletRequestBuilder save(String body) {
        return put(PATH).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                .contentType("application/json").content(body);
    }

    private void assertMe(boolean enabled, boolean verified) throws Exception {
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.mailNotificationEnabled").value(enabled))
                .andExpect(jsonPath("$.emailVerified").value(verified));
    }
}
