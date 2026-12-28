package org.yanyuan.volunteer.account.controller;

import java.util.List;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.service.GitHubOAuthService;

@RestController
public class GitHubOAuthController {
    private static final Logger log = LoggerFactory.getLogger(GitHubOAuthController.class);
    private final GitHubOAuthService oauth;

    public GitHubOAuthController(GitHubOAuthService oauth) { this.oauth = oauth; }

    @Operation(operationId = "startGitHubAuthorization", summary = "AUTH-04 发起 GitHub 授权",
            description = "v0.2 开关开启后使用；state 绑定发起浏览器会话，有效期 5 分钟。", tags = "账号与登录")
    @ApiResponse(responseCode = "302", description = "跳转至 GitHub 授权页")
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND 功能未开放")
    @ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE 授权配置不可用")
    @ApiResponse(responseCode = "500", description = "INTERNAL_ERROR 授权发起失败")
    @GetMapping("/api/v1/auth/github/authorize")
    public ResponseEntity<Void> authorize(HttpServletRequest request) {
        oauth.checkAvailability();
        return ResponseEntity.status(302).location(oauth.authorize(request.getSession(true)))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("Referrer-Policy", "no-referrer").build();
    }

    @ExceptionHandler(GitHubOAuthService.Unavailable.class)
    public ResponseEntity<OAuthError> unavailable(GitHubOAuthService.Unavailable exception) {
        boolean enabled = exception.enabled();
        return ResponseEntity.status(enabled ? 503 : 404).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new OAuthError(enabled ? "SERVICE_UNAVAILABLE" : "RESOURCE_NOT_FOUND",
                        enabled ? "GitHub 登录暂不可用，请使用邮箱登录" : "功能暂未开放",
                        null, UUID.randomUUID(), List.of()));
    }

    public record OAuthError(String code, String message, String field, UUID traceId, List<Object> details) {}

    @ExceptionHandler(Exception.class)
    public ResponseEntity<OAuthError> failed(Exception exception) {
        var error = new OAuthError("INTERNAL_ERROR", "授权发起失败，请稍后重试", null, UUID.randomUUID(), List.of());
        log.error("OAuth authorization failed, traceId={}, exception={}", error.traceId(), exception.getClass().getName());
        return ResponseEntity.internalServerError().header(HttpHeaders.CACHE_CONTROL, "no-store").body(error);
    }
}
