package org.yanyuan.volunteer.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.SessionStore;
import org.yanyuan.volunteer.audit.service.AuditService;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {"app.roster.enabled=true",
        "app.application.snapshot-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@Transactional
class RosterEndpointTest {
    private static final String PATH = "/api/v1/opportunities/{id}/applications";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionStore sessions;
    // 审计走 REQUIRES_NEW 独立事务，测试外层未提交的数据对外不可见，改用 Spy 验证调用。
    @MockitoSpyBean AuditService audit;
    private final List<Cookie> cookies = new ArrayList<>();
    private UUID organizer;
    private UUID applicant;
    private Cookie owner;

    @BeforeEach
    void setup() {
        organizer = account("PARTICIPANT", "ORGANIZER");
        applicant = account("PARTICIPANT");
        owner = signIn(organizer, "PARTICIPANT", "ORGANIZER");
    }

    @AfterEach
    void signOut() {
        cookies.forEach(cookie -> sessions.revoke(cookie.getValue()));
    }

    private UUID account(String... roles) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", id);
        for (String role : roles) {
            jdbc.update("INSERT INTO role_assignment(account_id, role, effective_at) VALUES (?, ?, now())", id, role);
        }
        return id;
    }

    private Cookie signIn(UUID account, String... roles) {
        Cookie cookie = new Cookie("YY_SESSION", sessions.issue(account, List.of(roles), "ACTIVE").token());
        cookies.add(cookie);
        return cookie;
    }

    private UUID activity(UUID owner, String mode) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, title, description, kind, status, deadline_at,
                                        capacity, application_mode)
                VALUES (?, ?, '名单活动', '', 'VOLUNTEER', 'RECRUITING', now() + interval '1 day', 10, ?)
                """, id, owner, mode);
        jdbc.update("INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), id, Timestamp.from(Instant.now().plus(2, ChronoUnit.DAYS)),
                Timestamp.from(Instant.now().plus(2, ChronoUnit.DAYS).plusSeconds(3600)));
        return id;
    }

    private UUID application(UUID opportunity, UUID person, String status, Instant submittedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version, submitted_at)
                VALUES (?, ?, ?, ?, 1, ?)
                """, id, opportunity, person, status, Timestamp.from(submittedAt));
        return id;
    }

    /** retainedUntil 之前的字段按披露范围保存；encrypted 里的走密文，plain 里的走明文值。 */
    private void disclose(UUID application, Instant retainUntil, List<String> codes,
                          Map<String, String> encrypted, Map<String, String> plain) {
        // 授予时间必须早于保留截止；过期用例的截止在过去，统一前移一天满足约束。
        jdbc.update("""
                INSERT INTO disclosure(application_id, granted_at, template_version, visible_phase, retain_until)
                VALUES (?, ?::timestamptz - interval '1 day', 1, 'CONFIRMED', ?)
                """, application, Timestamp.from(retainUntil), Timestamp.from(retainUntil));
        for (String code : codes) {
            jdbc.update("INSERT INTO disclosure_field(application_id, field_code) VALUES (?, ?)", application, code);
        }
        encrypted.forEach((code, value) -> jdbc.update(
                "INSERT INTO application_value(application_id, field_code, encrypted_value) VALUES (?, ?, ?)",
                application, code, encrypt(application, code, value)));
        plain.forEach((code, value) -> jdbc.update(
                "INSERT INTO application_value(application_id, field_code, value_text) VALUES (?, ?, ?)",
                application, code, value));
    }

    private byte[] encrypt(UUID application, String code, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(new byte[32], "AES"));
            cipher.updateAAD((application + ":" + code).getBytes(StandardCharsets.UTF_8));
            byte[] data = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(12 + data.length).put(cipher.getIV()).put(data).array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    void requiresOrganizerOrOperatorWithAudit() throws Exception {
        UUID id = activity(organizer, "REVIEW");
        mvc.perform(get(PATH, id)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        UUID outsider = account("PARTICIPANT");
        Cookie visitor = signIn(outsider, "PARTICIPANT");
        mvc.perform(get(PATH, id).cookie(visitor)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(audit).recordRosterDenied(eq(outsider), eq(id), org.mockito.ArgumentMatchers.any());

        UUID operator = account("PARTICIPANT", "ADMIN");
        Cookie adminSession = signIn(operator, "PARTICIPANT", "ADMIN");
        mvc.perform(get(PATH, id).cookie(adminSession)).andExpect(status().isOk());
        mvc.perform(get(PATH, id).cookie(adminSession)).andExpect(status().isOk());
        verify(audit, times(2)).recordRosterViewed(eq(operator), eq(id));

        mvc.perform(get(PATH, id).cookie(owner)).andExpect(status().isOk());
        verify(audit, times(0)).recordRosterViewed(eq(organizer), eq(id));
        verify(audit, times(0)).recordRosterDenied(eq(organizer), eq(id), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsEmptyPageForOrganizer() throws Exception {
        UUID id = activity(organizer, "DIRECT");
        mvc.perform(get(PATH, id).cookie(owner)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void revealsOnlyDisclosedFieldsAfterConfirmation() throws Exception {
        UUID id = activity(organizer, "REVIEW");
        Instant submitted = Instant.parse("2030-01-01T00:00:00Z");
        Instant retain = Instant.now().plus(30, ChronoUnit.DAYS);
        UUID confirmed = application(id, applicant, "CONFIRMED", submitted);
        // 姓名走密文、班级走明文；手机号保存了快照但未声明披露，名单不得出现。
        disclose(confirmed, retain, List.of("name", "grade"), Map.of("name", "张三", "phone", "13800000000"),
                Map.of("grade", "2025"));
        UUID other = account("PARTICIPANT");
        UUID pending = application(id, other, "PENDING", submitted.plusSeconds(60));
        disclose(pending, retain, List.of("name"), Map.of("name", "张三"), Map.of());

        mvc.perform(get(PATH, id).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                // 倒序：后提交的待审核在前；待审核未到可见阶段，联系方式整体缺省。
                .andExpect(jsonPath("$.items[0].applicationId").value(pending.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].contactExpired").value(false))
                .andExpect(jsonPath("$.items[0].contact").doesNotExist())
                .andExpect(jsonPath("$.items[1].applicationId").value(confirmed.toString()))
                .andExpect(jsonPath("$.items[1].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[1].contactExpired").value(false))
                .andExpect(jsonPath("$.items[1].contact.name").value("张三"))
                .andExpect(jsonPath("$.items[1].contact.grade").value("2025"))
                .andExpect(jsonPath("$.items[1].contact.phone").doesNotExist())
                .andExpect(jsonPath("$.items[1].opportunityId").value(id.toString()))
                .andExpect(jsonPath("$.items[1].opportunityTitle").value("名单活动"));
    }

    @Test
    void expiresContactAfterRetention() throws Exception {
        UUID id = activity(organizer, "DIRECT");
        UUID confirmed = application(id, applicant, "CONFIRMED", Instant.parse("2030-01-01T00:00:00Z"));
        disclose(confirmed, Instant.now().minusSeconds(60), List.of("name"), Map.of("name", "张三"), Map.of());

        mvc.perform(get(PATH, id).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].contactExpired").value(true))
                .andExpect(jsonPath("$.items[0].contact").doesNotExist());
    }

    @Test
    void filtersByStatusAndPaginatesStably() throws Exception {
        UUID id = activity(organizer, "DIRECT");
        Instant base = Instant.parse("2030-01-01T00:00:00Z");
        for (int i = 0; i < 4; i++) {
            application(id, account("PARTICIPANT"), i < 3 ? "CONFIRMED" : "PENDING", base.plusSeconds(i * 60L));
        }

        mvc.perform(get(PATH, id).cookie(owner).queryParam("status", "CONFIRMED").queryParam("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].submittedAt").value("2030-01-01T00:02:00Z"))
                .andExpect(jsonPath("$.items[1].submittedAt").value("2030-01-01T00:01:00Z"));

        mvc.perform(get(PATH, id).cookie(owner).queryParam("status", "CONFIRMED")
                        .queryParam("page", "2").queryParam("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].submittedAt").value("2030-01-01T00:00:00Z"));
    }

    @Test
    void rejectsInvalidQueriesAndMissingActivity() throws Exception {
        UUID id = activity(organizer, "DIRECT");
        mvc.perform(get(PATH, id).cookie(owner).queryParam("status", "FOO"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIELD_INVALID"))
                .andExpect(jsonPath("$.field").value("status"));
        mvc.perform(get(PATH, id).cookie(owner).queryParam("page", "0"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.field").value("page"));
        mvc.perform(get(PATH, id).cookie(owner).queryParam("size", "21"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.field").value("size"));
        mvc.perform(get(PATH, UUID.randomUUID()).cookie(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
}
