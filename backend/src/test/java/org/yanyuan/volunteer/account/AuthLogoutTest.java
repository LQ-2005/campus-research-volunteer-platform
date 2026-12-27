package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = "app.session.cookie-secure=true")
@AutoConfigureMockMvc
class AuthLogoutTest {
    private static final String URL = "/api/v1/auth/logout";
    @Autowired private MockMvc mvc;
    @Autowired private SessionStore sessions;

    private Cookie csrfCookie() throws Exception {
        return mvc.perform(options(URL)).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private MockHttpServletRequestBuilder logout(Cookie csrf) {
        return post(URL).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    @Test
    void logoutRevokesOnlyCurrentSessionAndCanBeRepeated() throws Exception {
        UUID account = UUID.randomUUID();
        String current = sessions.issue(account, List.of("PARTICIPANT"), "ACTIVE").token();
        String other = sessions.issue(account, List.of("PARTICIPANT"), "ACTIVE").token();
        Cookie csrf = csrfCookie();
        try {
            var response = mvc.perform(logout(csrf).cookie(new Cookie("YY_SESSION", current)))
                    .andExpect(status().isNoContent()).andExpect(content().string(""))
                    .andExpect(cookie().value("YY_SESSION", ""))
                    .andExpect(cookie().maxAge("YY_SESSION", 0))
                    .andExpect(cookie().path("YY_SESSION", "/"))
                    .andExpect(cookie().httpOnly("YY_SESSION", true))
                    .andExpect(cookie().secure("YY_SESSION", true))
                    .andExpect(cookie().attribute("YY_SESSION", "SameSite", "Lax"))
                    .andReturn().getResponse();
            Cookie rotated = response.getCookie("XSRF-TOKEN");
            assertNotNull(rotated);
            assertNotEquals(csrf.getValue(), rotated.getValue());
            // revoke 返回 false 表明服务端已无此会话，而不只是删除了浏览器 Cookie。
            assertFalse(sessions.revoke(current));
            assertTrue(sessions.revoke(other));
            mvc.perform(logout(rotated).cookie(new Cookie("YY_SESSION", current)))
                    .andExpect(status().isNoContent()).andExpect(content().string(""));
        } finally {
            sessions.revoke(current);
            sessions.revoke(other);
        }
    }

    @Test
    void missingSessionStillReturns204() throws Exception {
        mvc.perform(logout(csrfCookie())).andExpect(status().isNoContent())
                .andExpect(content().string(""))
                .andExpect(cookie().maxAge("YY_SESSION", 0));
    }

    @Test
    void unknownSessionStillReturns204() throws Exception {
        mvc.perform(logout(csrfCookie()).cookie(new Cookie("YY_SESSION", "unknown-session")))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    @Test
    void missingCsrfDoesNotRevokeSession() throws Exception {
        String token = sessions.issue(UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE").token();
        try {
            mvc.perform(post(URL).cookie(new Cookie("YY_SESSION", token)))
                    .andExpect(status().isForbidden()).andExpect(cookie().doesNotExist("YY_SESSION"));
            assertTrue(sessions.revoke(token));
        } finally {
            sessions.revoke(token);
        }
    }

    @Test
    void incorrectCsrfDoesNotRevokeSession() throws Exception {
        String token = sessions.issue(UUID.randomUUID(), List.of("PARTICIPANT"), "ACTIVE").token();
        try {
            mvc.perform(post(URL).cookie(csrfCookie(), new Cookie("YY_SESSION", token))
                    .header("X-XSRF-TOKEN", "incorrect"))
                    .andExpect(status().isForbidden());
            assertTrue(sessions.revoke(token));
        } finally {
            sessions.revoke(token);
        }
    }
}
