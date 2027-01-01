package org.yanyuan.volunteer.governance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.service.AuthService;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrganizerReviewEndpointTest {
    private static final String PATH = "/api/v1/admin/organizer-applications";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuthService auth;
    private UUID operator;
    private Cookie admin;
    private Cookie user;

    @BeforeEach
    void signIn() {
        String email = UUID.randomUUID().toString().substring(0, 12) + "@example.org";
        var login = new LoginRequest(email, "Example12345");
        operator = auth.register(new RegisterRequest(email, login.password(), null)).orElseThrow().accountId();
        user = new Cookie("YY_SESSION", auth.loginUser(login).sessionToken());
        jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, 'ADMIN', now())", operator);
        admin = new Cookie("YY_SESSION", auth.loginAsAdministrator(login).sessionToken());
    }

    @AfterEach
    void signOut() {
        if (user != null) auth.logout(user.getValue());
        if (admin != null) auth.logout(admin.getValue());
    }

    @Test
    void requiresAdminEntryAndLiveRole() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(PATH).cookie(user)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ? AND role = 'ADMIN'", operator);
        mvc.perform(get(PATH).cookie(admin)).andExpect(status().isForbidden());
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", operator);
        mvc.perform(get(PATH).cookie(admin)).andExpect(status().isUnauthorized());
    }

    private UUID insert(String status, String statement, int day) {
        UUID applicant = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", applicant);
        jdbc.update("""
                INSERT INTO organizer_request(id, applicant_id, status, description, submitted_at, reviewed_at)
                VALUES (?, ?, ?, ?, timestamptz '2100-01-01 00:00:00+00' + ? * interval '1 day',
                        CASE WHEN ? = 'PENDING' THEN NULL ELSE timestamptz '2100-02-01 00:00:00+00' END)
                """, UUID.randomUUID(), applicant, status, statement, day, status);
        return applicant;
    }

    @Test
    void filtersBeforePagingAndKeepsTotalsBeyondLastPage() throws Exception {
        int total = jdbc.queryForObject("SELECT count(*) FROM organizer_request WHERE status = 'PENDING'", Integer.class) + 3;
        UUID older = insert("PENDING", "较早申请", 1);
        insert("PENDING", "较新申请", 2);
        insert("PENDING", "最新待审", 3);
        insert("APPROVED", "已通过", 4);
        mvc.perform(get(PATH).cookie(admin).param("status", "PENDING").param("page", "2").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(total))
                .andExpect(jsonPath("$.totalPages").value(Math.ceilDiv(total, 2)))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items[0].accountId").value(older.toString()))
                .andExpect(jsonPath("$.items[0].statement").value("较早申请"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].reviewedAt").isEmpty());
        mvc.perform(get(PATH).cookie(admin).param("status", "PENDING").param("page", "2147483647"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(total))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void listsAllStatusesAndBreaksTimeTiesById() throws Exception {
        int total = jdbc.queryForObject("SELECT count(*) FROM organizer_request", Integer.class) + 2;
        UUID approved = insert("APPROVED", "已通过", 1);
        UUID rejected = insert("REJECTED", "已驳回", 1);
        var ids = jdbc.queryForList("SELECT id FROM organizer_request WHERE applicant_id IN (?, ?) ORDER BY id DESC",
                UUID.class, approved, rejected);
        mvc.perform(get(PATH).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(total))
                .andExpect(jsonPath("$.items[0].applicationId").value(ids.get(0).toString()))
                .andExpect(jsonPath("$.items[1].applicationId").value(ids.get(1).toString()));
        for (String filter : new String[]{"APPROVED", "REJECTED"}) {
            mvc.perform(get(PATH).cookie(admin).param("status", filter).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].status").value(filter))
                    .andExpect(jsonPath("$.items[0].reviewedAt").value("2100-02-01T00:00:00Z"))
                    .andExpect(jsonPath("$.items[0].reviewConclusion").isEmpty());
        }
    }
}
