package org.yanyuan.volunteer.account.controller;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, true, tokens, "127.0.0.0/8", Duration.ofMinutes(15)))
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
        when(auth.loginUser(any())).thenThrow(new AuthService.LoginException("ACCOUNT_BANNED"));
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("student@example.org", "10.0.0." + i))
                    .andExpect(status().isForbidden()).andExpect(cookie().doesNotExist("YY_SESSION"));
        }
        mvc.perform(login("student@example.org", "10.0.0.11"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        verify(auth, times(10)).loginUser(any());
    }

    @Test
    void sourceIpLimitAppliesAcrossAccounts() throws Exception {
        when(auth.loginUser(any())).thenThrow(new AuthService.LoginException("ACCOUNT_BANNED"));
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("student" + i + "@example.org", "127.0.0.1"))
                    .andExpect(status().isForbidden());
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
        when(auth.loginUser(any())).thenThrow(new AuthService.LoginException("ACCOUNT_BANNED"));
        when(auth.loginAsAdministrator(any())).thenThrow(new AuthService.LoginException("ACCOUNT_BANNED"));
        for (int i = 0; i < 10; i++) {
            String path = i % 2 == 0 ? "/api/v1/auth/login" : "/api/v1/admin/auth/login";
            mvc.perform(login(path, "admin@example.org", "10.0.0." + i)).andExpect(status().isForbidden());
        }
        mvc.perform(login("/api/v1/admin/auth/login", "admin@example.org", "10.0.0.20"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        verify(auth, times(5)).loginUser(any());
        verify(auth, times(5)).loginAsAdministrator(any());
    }

    @Test
    void adminEntryLimitsSourceIpAcrossAccounts() throws Exception {
        when(auth.loginAsAdministrator(any())).thenThrow(new AuthService.LoginException("ACCOUNT_BANNED"));
        for (int i = 0; i < 10; i++) {
            mvc.perform(login("/api/v1/admin/auth/login", "admin" + i + "@example.org", "127.0.0.1"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(login("/api/v1/admin/auth/login", "another@example.org", "127.0.0.1"))
                .andExpect(status().isTooManyRequests()).andExpect(cookie().doesNotExist("YY_SESSION"));
        verify(auth, times(10)).loginAsAdministrator(any());
    }

    @Test
    void successfulLoginDoesNotIncreaseFailureLockAndResetsConsecutiveFailures() throws Exception {
        var failure = AuthService.LoginException.invalidCredentials();
        var success = new AuthService.LoginResult("token", new AuthService.SessionInfo(
                UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE", "USER", Instant.now().plusSeconds(3600)));
        when(auth.loginUser(any())).thenThrow(failure, failure, failure, failure)
                .thenReturn(success).thenThrow(failure, failure, failure, failure, failure);
        for (int i = 0; i < 4; i++) {
            mvc.perform(login("student@example.org", "127.0.0." + i)).andExpect(status().isUnauthorized());
        }
        mvc.perform(login("student@example.org", "127.0.0.5"))
                .andExpect(status().isOk()).andExpect(cookie().exists("YY_SESSION"));
        for (int i = 0; i < 4; i++) {
            mvc.perform(login("student@example.org", "127.0.0." + (i + 6))).andExpect(status().isUnauthorized());
        }
        mvc.perform(login("student@example.org", "127.0.0.10")).andExpect(status().isUnauthorized());
        mvc.perform(login("student@example.org", "127.0.0.11"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("连续登录失败次数过多，请稍后重试"));
        verify(auth, times(10)).loginUser(any());
    }

    @Test
    void consecutiveFailuresLockAcrossBothEntriesButFrequencyLimitIsSeparate() throws Exception {
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        when(auth.loginAsAdministrator(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 0; i < 5; i++) {
            String path = i % 2 == 0 ? "/api/v1/auth/login" : "/api/v1/admin/auth/login";
            mvc.perform(login(path, "locked@example.org", "192.0.2." + i)).andExpect(status().isUnauthorized());
        }
        mvc.perform(login("/api/v1/admin/auth/login", "locked@example.org", "192.0.2.10"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("连续登录失败次数过多，请稍后重试"));
        verify(auth, times(3)).loginUser(any());
        verify(auth, times(2)).loginAsAdministrator(any());
    }

    @Test
    void forwardedIpIsUsedOnlyWhenImmediatePeerIsTrusted() throws Exception {
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        for (int i = 1; i <= 10; i++) {
            mvc.perform(login("student" + i + "@example.org", "127.0.0.10")
                            .header("X-Forwarded-For", "203.0.113.5"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(login("other@example.org", "127.0.0.10").header("X-Forwarded-For", "203.0.113.5"))
                .andExpect(status().isTooManyRequests());

        mvc.perform(login("direct@example.org", "198.51.100.30").header("X-Forwarded-For", "203.0.113.5"))
                .andExpect(status().isUnauthorized());
        for (int i = 1; i <= 10; i++) {
            mvc.perform(login("chain" + i + "@example.org", "127.0.0.1")
                            .header("X-Forwarded-For", "203.0.113.9, 127.0.0.2"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(login("chain-over@example.org", "127.0.0.1")
                        .header("X-Forwarded-For", "203.0.113.9, 127.0.0.2"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void configuredThirtyMinuteLockSurvivesIdlePeriodLongerThanDefaultCacheTtl() throws Exception {
        var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        var filter = new CsrfFilter(tokens);
        var handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        filter.setRequestHandler(handler);
        AtomicLong now = new AtomicLong();
        Ticker ticker = now::get;
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, true, tokens, "", Duration.ofMinutes(30), ticker))
                .addFilters(filter).build();
        var failure = AuthService.LoginException.invalidCredentials();
        when(auth.loginUser(any())).thenThrow(failure, failure, failure, failure, failure)
                .thenReturn(new AuthService.LoginResult("session-after-lock", new AuthService.SessionInfo(
                        UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE", "USER", Instant.now().plusSeconds(3600))));
        for (int i = 0; i < 5; i++) {
            mvc.perform(login("expires@example.org", "192.0.2." + i)).andExpect(status().isUnauthorized());
        }

        now.set(Duration.ofMinutes(16).toNanos());
        mvc.perform(login("expires@example.org", "192.0.2.10"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "840"));
        verify(auth, times(5)).loginUser(any());

        now.set(Duration.ofMinutes(30).toNanos());
        mvc.perform(login("expires@example.org", "192.0.2.11"))
                .andExpect(status().isOk()).andExpect(cookie().exists("YY_SESSION"));
        verify(auth, times(6)).loginUser(any());
    }

    @Test
    void expectedLoginFailuresLogEntryCodeAndResponseTraceIdWithoutSecrets() throws Exception {
        String email = "private.person@example.org";
        String password = "SensitivePassword123!";
        String sessionToken = "private-session-token";
        String csrfToken = "private-csrf-token";
        when(auth.loginUser(any())).thenThrow(AuthService.LoginException.invalidCredentials());
        when(auth.loginAsAdministrator(any())).thenThrow(new AuthService.LoginException("ADMIN_ENTRY_REQUIRED"));

        Logger logger = (Logger) LoggerFactory.getLogger(AuthController.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var userResponse = mvc.perform(login("/api/v1/auth/login", email, "192.0.2.40")
                            .content("{\"accountName\":\"" + email + "\",\"password\":\"" + password + "\"}")
                            .cookie(new Cookie("YY_SESSION", sessionToken), new Cookie("EXTRA", csrfToken)))
                    .andExpect(status().isUnauthorized()).andReturn().getResponse();
            var adminResponse = mvc.perform(login("/api/v1/admin/auth/login", email, "192.0.2.41")
                            .content("{\"accountName\":\"" + email + "\",\"password\":\"" + password + "\"}")
                            .cookie(new Cookie("YY_SESSION", sessionToken), new Cookie("EXTRA", csrfToken)))
                    .andExpect(status().isForbidden()).andReturn().getResponse();

            String userTraceId = JsonPath.read(userResponse.getContentAsString(), "$.traceId");
            String adminTraceId = JsonPath.read(adminResponse.getContentAsString(), "$.traceId");
            String logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .collect(java.util.stream.Collectors.joining("\n"));

            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("entry=USER"));
            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("failureCode=INVALID_CREDENTIALS"));
            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("traceId=" + userTraceId));
            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("entry=ADMIN"));
            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("failureCode=ADMIN_ENTRY_REQUIRED"));
            org.junit.jupiter.api.Assertions.assertTrue(logged.contains("traceId=" + adminTraceId));
            org.junit.jupiter.api.Assertions.assertFalse(logged.contains(email));
            org.junit.jupiter.api.Assertions.assertFalse(logged.contains(password));
            org.junit.jupiter.api.Assertions.assertFalse(logged.contains(sessionToken));
            org.junit.jupiter.api.Assertions.assertFalse(logged.contains(csrfToken));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
