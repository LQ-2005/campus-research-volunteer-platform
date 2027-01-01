package org.yanyuan.volunteer.account.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GitHubIdentityClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper json;
    private final String clientId;
    private final String secret;
    private final String redirectUri;
    private final String tokenUri;
    private final String userUri;

    public GitHubIdentityClient(ObjectMapper json,
            @Value("${app.oauth.github.client-id:}") String clientId,
            @Value("${app.oauth.github.client-secret:}") String secret,
            @Value("${app.oauth.github.redirect-uri:}") String redirectUri,
            @Value("${app.oauth.github.token-uri:https://github.com/login/oauth/access_token}") String tokenUri,
            @Value("${app.oauth.github.user-uri:https://api.github.com/user}") String userUri) {
        this.json = json; this.clientId = clientId; this.secret = secret;
        this.redirectUri = redirectUri; this.tokenUri = tokenUri; this.userUri = userUri;
    }

    /** 两次外部请求共用十秒截止时间，外部调用期间不打开数据库事务。 */
    public String fetchSubject(String code, String verifier) {
        if (secret.isBlank()) throw OAuthCallbackException.unavailable();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        URI tokenEndpoint = endpoint(tokenUri);
        URI userEndpoint = endpoint(userUri);
        String form = "client_id=" + encode(clientId) + "&client_secret=" + encode(secret)
                + "&code=" + encode(code) + "&redirect_uri=" + encode(redirectUri)
                + "&code_verifier=" + encode(verifier);
        JsonNode token = send(HttpRequest.newBuilder(tokenEndpoint).timeout(remaining(deadline))
                .header("Accept", "application/json").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build());
        if (token.has("error") || !token.path("access_token").isTextual()
                || token.path("access_token").asText().isBlank()) throw OAuthCallbackException.failed();
        String accessToken = token.path("access_token").asText();
        if (!accessToken.matches("[A-Za-z0-9_\\-]+")) throw OAuthCallbackException.failed();
        JsonNode user = send(HttpRequest.newBuilder(userEndpoint).timeout(remaining(deadline))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "campus-volunteer-backend")
                .header("Authorization", "Bearer " + accessToken).GET().build());
        remaining(deadline);
        JsonNode id = user.path("id");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong() <= 0) throw OAuthCallbackException.failed();
        return id.asText();
    }

    private JsonNode send(HttpRequest request) {
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 500 || response.statusCode() == 429) throw OAuthCallbackException.unavailable();
            if (response.statusCode() != 200) throw OAuthCallbackException.failed();
            try {
                JsonNode body = json.readTree(response.body());
                if (body == null || !body.isObject()) throw OAuthCallbackException.failed();
                return body;
            } catch (IOException invalidJson) { throw OAuthCallbackException.failed(); }
        } catch (HttpTimeoutException timeout) {
            throw OAuthCallbackException.timeout();
        } catch (IOException unavailable) {
            throw OAuthCallbackException.unavailable();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw OAuthCallbackException.unavailable();
        }
    }

    private static Duration remaining(long deadline) {
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) throw OAuthCallbackException.timeout();
        return Duration.ofNanos(nanos);
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static URI endpoint(String value) {
        try {
            URI uri = URI.create(value);
            boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                    || !("https".equals(uri.getScheme()) || local && "http".equals(uri.getScheme())))
                throw OAuthCallbackException.unavailable();
            return uri;
        } catch (IllegalArgumentException invalid) { throw OAuthCallbackException.unavailable(); }
    }
}
