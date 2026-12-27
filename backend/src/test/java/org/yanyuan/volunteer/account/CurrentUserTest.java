package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CurrentUserTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuthService auth;
    @Autowired private SessionStore sessions;
    private UUID accountId;
    private String token;

    @BeforeEach
    void registerAndLogin() {
        String email = "me" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        accountId = auth.register(new RegisterRequest(email, "Example12345", null)).orElseThrow().accountId();
        token = auth.loginUser(new LoginRequest(email, "Example12345")).sessionToken();
    }

    @AfterEach
    void clearSession() { sessions.revoke(token); }

    @Test
    void returnsOnlyCurrentUsersPublicFields() throws Exception {
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token))
                .param("accountId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.roles[0]").value("PARTICIPANT"))
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.profileCompleted").value(false))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.mailNotificationEnabled").value(false))
                .andExpect(jsonPath("$.displayName").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.emailKey").doesNotExist())
                .andExpect(jsonPath("$.sessionToken").doesNotExist())
                .andExpect(cookie().exists("XSRF-TOKEN"));
    }

    @Test
    void readsLatestRolesAndEmailFlags() throws Exception {
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ?", accountId);
        jdbc.update("INSERT INTO role_assignment VALUES (?, 'ORGANIZER', 'ACTIVE', CURRENT_TIMESTAMP)", accountId);
        jdbc.update("INSERT INTO role_assignment VALUES (?, 'ADMIN', 'ACTIVE', CURRENT_TIMESTAMP + INTERVAL '1 day')", accountId);
        jdbc.update("UPDATE account SET notification_email_enc = decode('01', 'hex'), email_verified_at = CURRENT_TIMESTAMP, mail_enabled = true WHERE id = ?", accountId);
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("ORGANIZER"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.mailNotificationEnabled").value(true));
    }

    @Test
    void missingAndUnknownSessionsReturn401WithoutUserData() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.accountId").doesNotExist());
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", "unknown")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void bannedAccountRevokesSessionEvenAfterUnban() throws Exception {
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", accountId);
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertTrue(sessions.find(token).isEmpty());
        jdbc.update("UPDATE account SET status = 'ACTIVE' WHERE id = ?", accountId);
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deletedAccountCannotUseOldSession() throws Exception {
        jdbc.update("DELETE FROM role_assignment WHERE account_id = ?", accountId);
        jdbc.update("DELETE FROM account WHERE id = ?", accountId);
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isUnauthorized());
        assertTrue(sessions.find(token).isEmpty());
    }

    @Test
    void logoutMakesCurrentUserUnavailable() throws Exception {
        Cookie csrf = mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("XSRF-TOKEN");
        mvc.perform(post("/api/v1/auth/logout").cookie(csrf, new Cookie("YY_SESSION", token))
                .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", token)))
                .andExpect(status().isUnauthorized());
    }
}
