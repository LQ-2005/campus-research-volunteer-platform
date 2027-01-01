package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;
import org.yanyuan.volunteer.account.mapper.OAuthIdentityRepository;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = {"app.oauth.github.enabled=true", "app.oauth.github.client-id=stub-client",
        "app.oauth.github.client-secret=stub-secret", "app.oauth.github.redirect-uri=http://localhost/callback",
        "app.session.cookie-secure=true"})
@AutoConfigureMockMvc
class GitHubCallbackTest {
    private static final HttpServer STUB = startStub();
    private static volatile String mode = "ok";
    private static volatile String subject;
    private static volatile String tokenForm;
    private static volatile String userAuthorization;
    private static final AtomicInteger calls = new AtomicInteger();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    @MockitoSpyBean OAuthIdentityRepository identities;
    private final List<String> tokens = new CopyOnWriteArrayList<>();
    private UUID localAccount;

    static HttpServer startStub() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/token", exchange -> {
                calls.incrementAndGet();
                tokenForm = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if ("timeout".equals(mode)) {
                    try { Thread.sleep(11_000); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                }
                String body = "invalid".equals(mode) ? "{\"error\":\"bad_verification_code\"}"
                        : "{\"access_token\":\"stub_token\",\"token_type\":\"bearer\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                try (exchange) {
                    exchange.sendResponseHeaders("unavailable".equals(mode) ? 503 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.createContext("/user", exchange -> {
                userAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
                String body = "malformed".equals(mode) ? "{\"id\":\"invalid\"}"
                        : "{\"id\":" + subject + ",\"email\":\"same@example.org\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                try (exchange) {
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.start();
            return server;
        } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
    }

    @DynamicPropertySource
    static void endpoints(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + STUB.getAddress().getPort();
        registry.add("app.oauth.github.token-uri", () -> base + "/token");
        registry.add("app.oauth.github.user-uri", () -> base + "/user");
    }

    @BeforeEach void prepare() {
        subject = Long.toString(System.nanoTime());
        mode = "ok";
        calls.set(0);
    }

    @AfterEach void cleanup() {
        reset(identities);
        tokens.forEach(sessions::revoke);
        var ids = jdbc.query("SELECT account_id FROM oauth_identity WHERE provider='github' AND subject=?",
                (rs, n) -> rs.getObject(1, UUID.class), subject);
        jdbc.update("DELETE FROM oauth_identity WHERE provider='github' AND subject=?", subject);
        for (UUID id : ids) {
            jdbc.update("DELETE FROM role_assignment WHERE account_id=?", id);
            jdbc.update("DELETE FROM account WHERE id=?", id);
        }
        if (localAccount != null) jdbc.update("DELETE FROM account WHERE id=?", localAccount);
    }

    @AfterAll static void stopStub() { STUB.stop(0); }

    private Attempt start() throws Exception {
        var result = mvc.perform(get("/api/v1/auth/github/authorize")).andExpect(status().isFound()).andReturn();
        var params = UriComponentsBuilder.fromUriString(result.getResponse().getHeader("Location")).build().getQueryParams();
        return new Attempt((MockHttpSession) result.getRequest().getSession(false),
                params.getFirst("state"), params.getFirst("code_challenge"));
    }

    private MockHttpServletResponse callback(Attempt attempt) throws Exception {
        var response = mvc.perform(get("/api/v1/auth/github/callback").session(attempt.session())
                .param("state", attempt.state()).param("code", "stub-code")).andReturn().getResponse();
        Cookie cookie = response.getCookie("YY_SESSION");
        if (cookie != null) tokens.add(cookie.getValue());
        return response;
    }

    private int accountCount() { return jdbc.queryForObject("SELECT count(*) FROM account", Integer.class); }
    private int bindingCount() { return jdbc.queryForObject("SELECT count(*) FROM oauth_identity WHERE subject=?", Integer.class, subject); }
    private record Attempt(MockHttpSession session, String state, String challenge) {}

    @Test void firstLoginAndRepeatUseOneAccountAndNeverMergeByEmail() throws Exception {
        localAccount = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id,email_key) VALUES (?, 'same@example.org')", localAccount);
        int before = accountCount();
        Attempt attempt = start();
        var response = callback(attempt);
        assertEquals(302, response.getStatus());
        assertEquals("/", response.getHeader("Location"));
        assertEquals("", response.getContentAsString());
        Cookie cookie = response.getCookie("YY_SESSION");
        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.getSecure());
        assertNotNull(response.getCookie("XSRF-TOKEN"));
        var loggedIn = sessions.find(cookie.getValue()).orElseThrow();
        assertNotEquals(localAccount, loggedIn.accountId());
        assertEquals(List.of("PARTICIPANT"), loggedIn.roles());
        mvc.perform(get("/api/v1/me").cookie(cookie)).andExpect(status().isOk());
        assertEquals(before + 1, accountCount());
        assertEquals(1, bindingCount());
        assertEquals("Bearer stub_token", userAuthorization);
        var fields = java.util.Arrays.stream(tokenForm.split("&")).map(v -> v.split("=", 2))
                .collect(java.util.stream.Collectors.toMap(v -> v[0], v -> URLDecoder.decode(v[1], StandardCharsets.UTF_8)));
        assertEquals("stub-secret", fields.get("client_secret"));
        assertEquals(attempt.challenge(), Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(fields.get("code_verifier").getBytes(StandardCharsets.US_ASCII))));
        assertEquals(401, callback(attempt).getStatus());
        assertEquals(1, calls.get());
        var again = callback(start());
        assertEquals(loggedIn.accountId(), sessions.find(again.getCookie("YY_SESSION").getValue()).orElseThrow().accountId());
        assertEquals(before + 1, accountCount());
    }

    @Test void cancellationAndWrongStateNeverCallGitHub() throws Exception {
        int before = accountCount();
        Attempt attempt = start();
        mvc.perform(get("/api/v1/auth/github/callback").session(attempt.session())
                .param("state", attempt.state()).param("error", "access_denied"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("OAUTH_FAILED"))
                .andExpect(cookie().doesNotExist("YY_SESSION"));
        assertEquals(401, callback(attempt).getStatus());
        Attempt another = start();
        assertEquals(401, callback(new Attempt(another.session(), "wrong-state", another.challenge())).getStatus());
        mvc.perform(get("/api/v1/auth/github/callback").param("code", "stub-code"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, calls.get());
        assertEquals(before, accountCount());
    }

    @Test void timeoutLeavesNoAccountOrSession() throws Exception {
        mode = "timeout";
        int before = accountCount();
        var response = callback(start());
        assertEquals(504, response.getStatus());
        assertTrue(response.getContentAsString().contains("OAUTH_TIMEOUT"));
        assertNull(response.getCookie("YY_SESSION"));
        assertEquals(before, accountCount());
        assertEquals(0, bindingCount());
    }

    @Test void providerFailuresLeaveNoAccount() throws Exception {
        int before = accountCount();
        for (String failure : List.of("invalid", "malformed", "unavailable")) {
            mode = failure;
            var response = callback(start());
            assertEquals("unavailable".equals(failure) ? 503 : 401, response.getStatus());
            assertNull(response.getCookie("YY_SESSION"));
        }
        assertEquals(before, accountCount());
        assertEquals(0, bindingCount());
    }

    @Test void failedBindingRollsBackAccountAndRole() throws Exception {
        int before = accountCount();
        int roles = jdbc.queryForObject("SELECT count(*) FROM role_assignment", Integer.class);
        doThrow(new IllegalStateException("private-provider-detail")).when(identities).bind(any(), eq(subject));
        var response = callback(start());
        assertEquals(500, response.getStatus());
        assertFalse(response.getContentAsString().contains("private-provider-detail"));
        assertNull(response.getCookie("YY_SESSION"));
        assertEquals(before, accountCount());
        assertEquals(roles, jdbc.queryForObject("SELECT count(*) FROM role_assignment", Integer.class));
    }

    @Test void concurrentFirstLoginsCreateOneBindingAndOneParticipant() throws Exception {
        int before = accountCount();
        Attempt first = start();
        Attempt second = start();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> callback(first));
            var b = executor.submit(() -> callback(second));
            assertEquals(302, a.get().getStatus());
            assertEquals(302, b.get().getStatus());
        }
        assertEquals(1, bindingCount());
        assertEquals(before + 1, accountCount());
    }

    @Test void bannedAdminAndRevokedBindingCannotLoginThroughPublicOAuth() throws Exception {
        var first = callback(start());
        UUID id = sessions.find(first.getCookie("YY_SESSION").getValue()).orElseThrow().accountId();
        jdbc.update("UPDATE account SET status='BANNED' WHERE id=?", id);
        assertEquals(401, callback(start()).getStatus());
        jdbc.update("UPDATE account SET status='ACTIVE' WHERE id=?", id);
        jdbc.update("INSERT INTO role_assignment(account_id,role,effective_at) VALUES (?, 'ADMIN', now())", id);
        assertEquals(401, callback(start()).getStatus());
        jdbc.update("UPDATE oauth_identity SET revoked_at=now() WHERE account_id=?", id);
        assertEquals(401, callback(start()).getStatus());
        assertEquals(1, bindingCount());
    }
}
