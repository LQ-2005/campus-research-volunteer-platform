package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = "app.session.cookie-secure=true")
@AutoConfigureMockMvc
@Transactional
class AdminLoginTest {
    private static final String ADMIN_URL = "/api/v1/admin/auth/login";
    private static final AtomicInteger IP_SEQUENCE = new AtomicInteger();
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuthService auth;
    @Autowired private SessionStore sessions;
    private UUID accountId;
    private String email;
    private String sourceIp;
    private String issuedToken;

    @BeforeEach
    void createAccount() {
        sourceIp = "192.0.2." + IP_SEQUENCE.incrementAndGet();
        email = "admin" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        accountId = auth.register(new RegisterRequest(email, "Example12345", null)).orElseThrow().accountId();
    }

    @AfterEach
    void clearSession() { sessions.revoke(issuedToken); }

    private void grantAdmin() {
        jdbc.update("INSERT INTO role_assignment (account_id, role, effective_at) VALUES (?, 'ADMIN', CURRENT_TIMESTAMP)", accountId);
    }

    private Cookie csrf() throws Exception {
        return mvc.perform(options(ADMIN_URL)).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private MockHttpServletRequestBuilder login(String path, String password) throws Exception {
        Cookie csrf = csrf();
        return post(path).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                .with(request -> { request.setRemoteAddr(sourceIp); return request; })
                .contentType("application/json")
                .content("{\"accountName\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    @Test
    void adminLoginCreatesUsableSessionAndRotatesCsrf() throws Exception {
        grantAdmin();
        Cookie before = csrf();
        var response = mvc.perform(post(ADMIN_URL)
                .cookie(before).header("X-XSRF-TOKEN", before.getValue())
                .with(request -> { request.setRemoteAddr(sourceIp); return request; })
                .contentType("application/json")
                .content("{\"accountName\":\"" + email + "\",\"password\":\"Example12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entry").value("ADMIN"))
                .andExpect(jsonPath("$.accountId").value(accountId.toString()))
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"))
                .andExpect(cookie().httpOnly("YY_SESSION", true))
                .andExpect(cookie().secure("YY_SESSION", true))
                .andExpect(cookie().path("YY_SESSION", "/"))
                .andExpect(cookie().attribute("YY_SESSION", "SameSite", "Lax"))
                .andReturn().getResponse();
        issuedToken = response.getCookie("YY_SESSION").getValue();
        assertTrue(sessions.find(issuedToken).isPresent());
        Cookie rotated = response.getCookie("XSRF-TOKEN");
        assertNotEquals(before.getValue(), rotated.getValue());
        mvc.perform(get("/api/v1/me").cookie(new Cookie("YY_SESSION", issuedToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.roles[0]").value("ADMIN"));
        mvc.perform(post("/api/v1/auth/logout").cookie(rotated, new Cookie("YY_SESSION", issuedToken))
                .header("X-XSRF-TOKEN", rotated.getValue())).andExpect(status().isNoContent());
        assertTrue(sessions.find(issuedToken).isEmpty());
    }

    @Test
    void bothEntriesRejectRoleMismatchAndIgnoreClientEntry() throws Exception {
        mvc.perform(login(ADMIN_URL, "Example12345"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_ENTRY_REQUIRED"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
        grantAdmin();
        mvc.perform(login("/api/v1/auth/login", "Example12345")
                .content("{\"accountName\":\"" + email + "\",\"password\":\"Example12345\",\"entry\":\"ADMIN\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_ENTRY_REQUIRED"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
    }

    @Test
    void invalidPasswordAndUnknownAccountReturn401() throws Exception {
        grantAdmin();
        mvc.perform(login(ADMIN_URL, "wrong"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
        email = "missing" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        mvc.perform(login(ADMIN_URL, "Example12345"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
    }

    @Test
    void bannedAdministratorCannotLogin() throws Exception {
        grantAdmin();
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", accountId);
        mvc.perform(login(ADMIN_URL, "Example12345"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"revoked", "future"})
    void ineffectiveAdminRoleCannotLogin(String state) throws Exception {
        grantAdmin();
        if (state.equals("revoked")) {
            jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ADMIN'", accountId);
        } else {
            jdbc.update("UPDATE role_assignment SET effective_at = CURRENT_TIMESTAMP + INTERVAL '1 day' WHERE account_id = ? AND role = 'ADMIN'", accountId);
        }
        mvc.perform(login(ADMIN_URL, "Example12345"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_ENTRY_REQUIRED"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void missingOrWrongCsrfIsRejected(boolean includeWrongToken) throws Exception {
        grantAdmin();
        var request = post(ADMIN_URL).contentType("application/json")
                .content("{\"accountName\":\"" + email + "\",\"password\":\"Example12345\"}");
        if (includeWrongToken) {
            request.cookie(csrf()).header("X-XSRF-TOKEN", "incorrect");
        }
        mvc.perform(request).andExpect(status().isForbidden()).andExpect(cookie().doesNotExist("YY_SESSION"));
    }
}
