package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.dto.LoginRequest;
import org.yanyuan.volunteer.account.dto.RegisterRequest;
import org.yanyuan.volunteer.account.service.AuthService;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProfileEndpointTest {
    private static final String PATH = "/api/v1/me/profile";
    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    private UUID id;
    private Cookie session;

    @DynamicPropertySource
    static void key(DynamicPropertyRegistry properties) {
        properties.add("app.profile.phone-key", ProfilePhones::key);
    }

    @BeforeEach
    void register() {
        String email = UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        id = auth.register(new RegisterRequest(email, "Example12345", "  昵称  ")).orElseThrow().accountId();
        session = new Cookie("YY_SESSION", auth.loginUser(new LoginRequest(email, "Example12345")).sessionToken());
    }

    @AfterEach
    void logout() {
        if (session != null) auth.logout(session.getValue());
    }

    @Test
    void emptyReadDoesNotCreateRowsOrReturnAnotherPersonsData() throws Exception {
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", other);
        jdbc.update("INSERT INTO profile(account_id, name) VALUES (?, 'another')", other);
        mvc.perform(get(PATH).cookie(session).param("accountId", other.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.basic.name").value(""))
                .andExpect(jsonPath("$.profileCompleted").value(false));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM profile WHERE account_id = ?", Integer.class, id));
    }

    @Test
    void readsStoredDataInTimeOrderAndKeepsDisplayNameSeparate() throws Exception {
        jdbc.update("""
                INSERT INTO profile(account_id, student_no, name, phone_cipher, class_name, grade, major)
                VALUES (?, 'S01', 'student', ?, 'A', '2026', 'SE')
                """, id, ProfilePhones.encrypt(id));
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at, available)
                VALUES (?, ?, '2027-01-01 11:00Z', '2027-01-01 12:00Z', false)
                """, UUID.randomUUID(), id);
        assertComplete(false);
        jdbc.update("""
                INSERT INTO availability(id, account_id, starts_at, ends_at)
                VALUES (?, ?, '2027-01-01 08:00Z', '2027-01-01 09:00Z')
                """, UUID.randomUUID(), id);
        assertComplete(true);
        jdbc.update("INSERT INTO profile_tag VALUES (?, 'SKILL', 'Java'), (?, 'INTEREST', 'music')", id, id);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.basic.studentNo").value("S01"))
                .andExpect(jsonPath("$.basic.name").value("student"))
                .andExpect(jsonPath("$.basic.phone").value("13000000000"))
                .andExpect(jsonPath("$.basic.className").value("A"))
                .andExpect(jsonPath("$.basic.grade").value("2026"))
                .andExpect(jsonPath("$.basic.major").value("SE"))
                .andExpect(jsonPath("$.skills[0]").value("Java"))
                .andExpect(jsonPath("$.interests[0]").value("music"))
                .andExpect(jsonPath("$.availability[0].startAt").value("2027-01-01T08:00:00Z"))
                .andExpect(jsonPath("$.availability[1].available").value(false));
        // TC-UT-PROF-001：逐项移除必填值，保留其余档案和可参与时段。
        for (String column : java.util.List.of("student_no", "name", "phone_cipher", "class_name", "grade", "major")) {
            Object original = jdbc.queryForObject("SELECT " + column + " FROM profile WHERE account_id = ?",
                    Object.class, id);
            jdbc.update("UPDATE profile SET " + column + " = NULL WHERE account_id = ?", id);
            assertComplete(false);
            jdbc.update("UPDATE profile SET " + column + " = ? WHERE account_id = ?", original, id);
        }
        assertComplete(true);
        jdbc.update("UPDATE profile SET grade = '  ' WHERE account_id = ?", id);
        assertComplete(false);
        jdbc.update("UPDATE account SET display_name = NULL WHERE id = ?", id);
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").doesNotExist());
    }

    private void assertComplete(boolean expected) throws Exception {
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.profileCompleted").value(expected));
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("昵称"))
                .andExpect(jsonPath("$.profileCompleted").value(expected));
    }

    private Cookie csrf() throws Exception {
        return mvc.perform(options(PATH)).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private MockHttpServletRequestBuilder update(String body) throws Exception {
        Cookie token = csrf();
        return put(PATH).cookie(session, token).header("X-XSRF-TOKEN", token.getValue())
                .contentType("application/json").content(body);
    }

    @Test
    void rechecksRolesAndRevokesBannedSession() throws Exception {
        jdbc.update("UPDATE role_assignment SET status = 'REVOKED' WHERE account_id = ?", id);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isForbidden());
        mvc.perform(update("{}")).andExpect(status().isForbidden());
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(DISTINCT action) FROM audit_event
                WHERE actor_id=? AND action IN ('PROF-01', 'PROF-02') AND result='DENIED'
                """, Integer.class, id));
        jdbc.update("UPDATE account SET status = 'BANNED' WHERE id = ?", id);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE account SET status = 'ACTIVE' WHERE id = ?", id);
        mvc.perform(get(PATH).cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void savesAndReadsBackProfileAndReplacesCollections() throws Exception {
        mvc.perform(update("""
                {
                  "basic": {"studentNo":" S02 ","name":"Student","phone":"13000000001",
                    "className":"A","grade":"2026","major":"SE"},
                  "interests":[" music ","music"], "skills":["Java"],
                  "availability":[{"startAt":"2027-01-01T08:00:00Z",
                    "endAt":"2027-01-01T09:00:00Z","available":true}]
                }
                """))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.basic.studentNo").value("S02"))
                .andExpect(jsonPath("$.basic.phone").value("13000000001"))
                .andExpect(jsonPath("$.interests").isArray())
                .andExpect(jsonPath("$.interests.length()").value(1))
                .andExpect(jsonPath("$.skills[0]").value("Java"))
                .andExpect(jsonPath("$.availability[0].available").value(true))
                .andExpect(jsonPath("$.profileCompleted").value(true));

        mvc.perform(get(PATH).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.basic.phone").value("13000000001"))
                .andExpect(jsonPath("$.profileCompleted").value(true));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM profile WHERE account_id = ?", Integer.class, id));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM profile_tag WHERE account_id = ?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM availability WHERE account_id = ?", Integer.class, id));
    }

    @Test
    void invalidProfileDoesNotWritePartialData() throws Exception {
        mvc.perform(update("""
                {"basic":{"studentNo":"S02","name":"Student","phone":"13000000001",
                  "className":"A","grade":"2026","major":"SE"},
                 "interests":[],"skills":[],"availability":[
                   {"startAt":"2027-01-01T09:00:00Z","endAt":"2027-01-01T08:00:00Z","available":true}]}
                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TIME_RANGE_INVALID"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM profile WHERE account_id = ?", Integer.class, id));
    }
}
