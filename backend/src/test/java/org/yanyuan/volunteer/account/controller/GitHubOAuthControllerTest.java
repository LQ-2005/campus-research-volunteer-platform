package org.yanyuan.volunteer.account.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.util.UriComponentsBuilder;
import org.yanyuan.volunteer.account.service.GitHubOAuthService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.oauth.github.enabled=true", "app.oauth.github.client-id=test-client",
        "app.oauth.github.redirect-uri=http://localhost:8080/api/v1/auth/github/callback",
        "server.servlet.session.cookie.secure=true"})
class GitHubOAuthControllerTest {
    private static GitHubOAuthController controller(GitHubOAuthService oauth) {
        return new GitHubOAuthController(oauth,
                org.mockito.Mockito.mock(org.yanyuan.volunteer.account.service.GitHubCallbackService.class),
                org.springframework.security.web.csrf.CookieCsrfTokenRepository.withHttpOnlyFalse(), true);
    }
    private static final String PATH = "/api/v1/auth/github/authorize";
    @LocalServerPort int port;

    @Test
    void redirectsWithoutLoggingInAndSetsProtectedSessionCookie() throws Exception {
        try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH
                    + "?redirect_uri=https://attacker.invalid&state=attacker-state")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(302, response.statusCode());
            URI location = URI.create(response.headers().firstValue("Location").orElseThrow());
            assertEquals("https", location.getScheme());
            assertEquals("github.com", location.getHost());
            assertEquals("/login/oauth/authorize", location.getPath());
            var parameters = UriComponentsBuilder.fromUri(location).build().getQueryParams();
            assertEquals("test-client", parameters.getFirst("client_id"));
            assertEquals("http://localhost:8080/api/v1/auth/github/callback",
                    URLDecoder.decode(parameters.getFirst("redirect_uri"), StandardCharsets.UTF_8));
            assertEquals("read:user user:email", URLDecoder.decode(parameters.getFirst("scope"), StandardCharsets.UTF_8));
            assertEquals("S256", parameters.getFirst("code_challenge_method"));
            assertNotEquals("attacker-state", parameters.getFirst("state"));
            assertFalse(parameters.containsKey("client_secret"));
            assertFalse(parameters.containsKey("code_verifier"));
            assertEquals("", response.body());
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
            String cookie = response.headers().allValues("Set-Cookie").stream()
                    .filter(value -> value.startsWith("YY_OAUTH_SESSION=")).findFirst().orElseThrow();
            assertTrue(cookie.contains("HttpOnly"));
            assertTrue(cookie.contains("Secure"));
            assertTrue(cookie.contains("SameSite=Lax"));
            assertTrue(cookie.contains("Path=/api/v1/auth/github"));
            assertTrue(response.headers().allValues("Set-Cookie").stream().noneMatch(value -> value.startsWith("YY_SESSION=")));
        }
    }

    @Test
    void disabledFeatureReturns404WithoutCreatingSession() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller(
                new GitHubOAuthService(false, "", ""))).build();
        var result = mvc.perform(get(PATH)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND")).andReturn();
        assertNull(result.getRequest().getSession(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-uri", "http://external.example/callback", "https://user:secret@example.org/callback"})
    void invalidConfigurationReturns503WithoutCreatingSession(String redirectUri) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller(
                new GitHubOAuthService(true, "test-client", redirectUri))).build();
        var result = mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.traceId").isNotEmpty()).andReturn();
        assertNull(result.getRequest().getSession(false));
        assertFalse(result.getResponse().getContentAsString().contains("secret"));
    }

    @Test
    void missingClientIdReturns503() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller(
                new GitHubOAuthService(true, "", "http://localhost/callback"))).build();
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable());
    }
}
