package org.yanyuan.volunteer.account;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

@Configuration(proxyBeanMethods = false)
class RegistrationConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    CookieCsrfTokenRepository csrfTokens() {
        var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> cookie.sameSite("Lax"));
        return tokens;
    }

    @Bean
    FilterRegistrationBean<CsrfFilter> registrationCsrf(CookieCsrfTokenRepository tokens) {
        var filter = new CsrfFilter(tokens);
        var handler = new CsrfTokenRequestAttributeHandler() {
            @Override
            public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
                return request.getHeader(token.getHeaderName());
            }
        };
        // 首次访问注册页时，客户端可向同一路径发 OPTIONS 取得 XSRF-TOKEN。
        handler.setCsrfRequestAttributeName(null);
        filter.setRequestHandler(handler);
        var registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/v1/auth/*", "/api/v1/admin/auth/*", "/api/v1/me",
                "/api/v1/me/profile", "/api/v1/me/notification-preferences", "/api/v1/me/organizer-application",
                "/api/v1/admin/organizer-applications/*", "/api/v1/opportunities", "/api/v1/opportunities/*",
                "/api/v1/applications/*", "/swagger-ui.html", "/swagger-ui/*",
                "/v3/api-docs", "/v3/api-docs/*");
        return registration;
    }
}
