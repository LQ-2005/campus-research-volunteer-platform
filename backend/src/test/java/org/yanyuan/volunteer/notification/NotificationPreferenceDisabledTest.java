package org.yanyuan.volunteer.notification;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;

@SpringBootTest(properties = "app.notification.preferences-enabled=false")
@AutoConfigureMockMvc
class NotificationPreferenceDisabledTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;

    @Test
    @Transactional
    void disabledPreferencesReturn404WithoutChangingData() throws Exception {
        String path = "/api/v1/me/notification-preferences";
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id, mail_enabled) VALUES (?, true)", id);
        String token = sessions.issue(id, List.of("PARTICIPANT"), "ACTIVE").token();
        try {
            Cookie csrf = mvc.perform(options(path)).andReturn().getResponse().getCookie("XSRF-TOKEN");
            mvc.perform(put(path).cookie(new Cookie("YY_SESSION", token), csrf)
                    .header("X-XSRF-TOKEN", csrf.getValue()).contentType("application/json")
                    .content("{\"mailEnabled\":false}"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            assertTrue(jdbc.queryForObject("SELECT mail_enabled FROM account WHERE id=?", Boolean.class, id));
        } finally {
            sessions.revoke(token);
        }
    }
}
