package org.yanyuan.volunteer.account.controller;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.yanyuan.volunteer.account.service.AuthService;

class AuthControllerLoginTest {
    private AuthService auth;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        auth = mock(AuthService.class);
        var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> cookie.sameSite("Lax"));
        var filter = new CsrfFilter(tokens);
        var handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        filter.setRequestHandler(handler);
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, true, tokens))
                .addFilters(filter).build();
    }

    private MockHttpServletRequestBuilder login(String email, String ip) {
        return login("/api/v1/auth/login", email, ip);
    }

    private MockHttpServletRequestBuilder login(String path, String email, String ip) {
        return post(path).contentType("application/json")
                .cookie(new Cookie("XSRF-TOKEN", "before-login"))
                .header("X-XSRF-TOKEN", "before-login")
                .with(request -> { request.setRemoteAddr(ip); return request; })
                .content("{\"accountName\":\"" + email + "\",\"password\":\"Example12345\"}");
    }

    @Test
    void successSetsSecureSessionAndRotatesCsrf() throws Exception {
        when(auth.loginUser(any())).thenReturn(new AuthService.LoginResult("session-secret",
                new AuthService.SessionInfo(UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE",
                        "USER", Instant.now().plusSeconds(3600))));
        var response = mvc.perform(login("student@example.org", "127.0.0.1"))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly("YY_SESSION", true))
                .andExpect(cookie().secure("YY_SESSION", true))
                .andExpect(cookie().attribute("YY_SESSION", "SameSite", "Lax"))
                .andExpect(jsonPath("$.entry").value("USER"))
                .andExpect(jsonPath("$.sessionToken").doesNotExist())
                .andReturn().getResponse();
        assertNotEquals("before-login", response.getCookie("XSRF-TOKEN").getValue());
    }

    @Test
    void missingCsrfNeverChecksCredentials() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"accountName\":\"student@example.org\",\"password\":\"Example12345\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(auth);
    }

    @Test
    void numericPasswordIsRejected() throws Exception {
        mvc.perform(login("student@example.org", "127.0.0.1")
                .content("{\"accountName\":\"student@example.org\",\"password\":12345678}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void accountLimitAppliesAcrossSourceIps() throws Exception {
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("student@example.org", "10.0.0." + i))
                    .andExpect(status().isUnauthorized()).andExpect(cookie().doesNotExist("YY_SESSION"));
        }
        mvc.perform(login("student@example.org", "10.0.0.11"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        verify(auth, times(10)).loginUser(any());
    }

    @Test
    void sourceIpLimitAppliesAcrossAccounts() throws Exception {
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("student" + i + "@example.org", "127.0.0.1"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(login("another@example.org", "127.0.0.1"))
                .andExpect(status().isTooManyRequests());
        verify(auth, times(10)).loginUser(any());
    }

    @Test
    void internalErrorUsesNeutralMessage() throws Exception {
        when(auth.loginUser(any())).thenThrow(new IllegalStateException("private detail"));
        mvc.perform(login("student@example.org", "127.0.0.1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("请求失败，请稍后重试"));
    }

    @Test
    void accountLimitIsSharedBetweenLoginEntries() throws Exception {
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        when(auth.loginAsAdministrator(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 0; i < 10; i++) {
            String path = i % 2 == 0 ? "/api/v1/auth/login" : "/api/v1/admin/auth/login";
            mvc.perform(login(path, "admin@example.org", "10.0.0." + i)).andExpect(status().isUnauthorized());
        }
        mvc.perform(login("/api/v1/admin/auth/login", "admin@example.org", "10.0.0.20"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        verify(auth, times(5)).loginUser(any());
        verify(auth, times(5)).loginAsAdministrator(any());
    }

    @Test
    void adminEntryLimitsSourceIpAcrossAccounts() throws Exception {
        when(auth.loginAsAdministrator(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("/api/v1/admin/auth/login", "admin" + i + "@example.org", "127.0.0.1"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(login("/api/v1/admin/auth/login", "another@example.org", "127.0.0.1"))
                .andExpect(status().isTooManyRequests()).andExpect(cookie().doesNotExist("YY_SESSION"));
        verify(auth, times(10)).loginAsAdministrator(any());
    }
}
