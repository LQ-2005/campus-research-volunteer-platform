package org.yanyuan.volunteer.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RegisterEndpointTest {
    private static final String URL = "/api/v1/auth/register";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;

    private Cookie csrf() throws Exception {
        return mvc.perform(options(URL)).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    private MockHttpServletRequestBuilder register(String email, String password, Cookie csrf) {
        var request = post(URL).contentType("application/json")
                .content("{\"accountName\":\"" + email + "\",\"password\":\"" + password + "\"}");
        if (csrf != null) request.cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
        return request;
    }

    private int accountCount(String email) {
        return jdbc.queryForObject("SELECT count(*) FROM account WHERE email_key = ?", Integer.class, email);
    }

    @Test
    void registrationCreatesOneAccountWithOnlyParticipantRole() throws Exception {
        String email = "register" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        var result = mvc.perform(register("  " + email.toUpperCase() + "  ", "Example12345", csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.roles").isArray())
                .andReturn();
        UUID accountId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accountId").asText());
        assertEquals(1, accountCount(email));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM role_assignment WHERE account_id = ?", Integer.class, accountId));
        assertEquals("PARTICIPANT", jdbc.queryForObject("SELECT role FROM role_assignment WHERE account_id = ?", String.class, accountId));
    }

    @Test
    void normalizedDuplicateReturns409WithoutExtraRows() throws Exception {
        String email = "dupe" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        mvc.perform(register(email, "Example12345", csrf())).andExpect(status().isCreated());
        mvc.perform(register("  " + email.toUpperCase() + " ", "Example12345", csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_ACCOUNT"));
        assertEquals(1, accountCount(email));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM role_assignment r JOIN account a ON a.id=r.account_id WHERE a.email_key=?", Integer.class, email));
    }

    @Test
    void weakPasswordReturns422AndDoesNotWriteRows() throws Exception {
        String email = "weak" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        mvc.perform(register(email, "weak", csrf())).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("password"));
        assertEquals(0, accountCount(email));
    }

    @Test
    void missingOrInvalidCsrfReturns403WithoutWrites() throws Exception {
        String email = "csrf" + UUID.randomUUID().toString().substring(0, 8) + "@example.org";
        mvc.perform(register(email, "Example12345", null)).andExpect(status().isForbidden());
        Cookie valid = csrf();
        mvc.perform(post(URL).cookie(new Cookie("XSRF-TOKEN", valid.getValue()))
                        .header("X-XSRF-TOKEN", "incorrect").contentType("application/json")
                        .content("{\"accountName\":\"" + email + "\",\"password\":\"Example12345\"}"))
                .andExpect(status().isForbidden());
        assertEquals(0, accountCount(email));
    }
}
