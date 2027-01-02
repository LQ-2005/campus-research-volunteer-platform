package org.yanyuan.volunteer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HealthEndpointTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void healthEndpointReportsApplicationStatus() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @Transactional
    void readinessRequiresDecisionOpportunityAndV11() throws Exception {
        jdbc.execute("ALTER TABLE decision_opportunity RENAME TO unavailable_link");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
        jdbc.execute("ALTER TABLE unavailable_link RENAME TO decision_opportunity");
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '11'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessRequiresApplicationTablesAndV12() throws Exception {
        for (String table : java.util.List.of("application_value", "disclosure", "disclosure_field",
                "idempotency_record", "mail_outbox", "promotion_event")) {
            jdbc.execute("ALTER TABLE " + table + " RENAME TO unavailable_table");
            mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
            jdbc.execute("ALTER TABLE unavailable_table RENAME TO " + table);
        }
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '12'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void readinessIsUpWhenV1ThroughV12MigrationsAreSuccessful() throws Exception {
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @Transactional
    void readinessRequiresWithdrawalRecordsAndV10() throws Exception {
        for (String table : java.util.List.of("application", "invitation", "waitlist_entry")) {
            jdbc.execute("ALTER TABLE " + table + " RENAME TO unavailable_table");
            mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
            jdbc.execute("ALTER TABLE unavailable_table RENAME TO " + table);
        }
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '10'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessRequiresSurveyEntryAndV9() throws Exception {
        jdbc.execute("ALTER TABLE survey_entry RENAME TO unavailable_entry");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
        jdbc.execute("ALTER TABLE unavailable_entry RENAME TO survey_entry");
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '9'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessRequiresPublicationTemplateAndV8() throws Exception {
        for (String table : java.util.List.of("template", "template_field")) {
            jdbc.execute("ALTER TABLE " + table + " RENAME TO unavailable_table");
            mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
            jdbc.execute("ALTER TABLE unavailable_table RENAME TO " + table);
        }
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '8'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenOrganizerRequestTableIsMissing() throws Exception {
        jdbc.execute("ALTER TABLE organizer_request RENAME TO unavailable_request");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessRequiresDecisionAuditAndNotificationTables() throws Exception {
        for (String table : java.util.List.of("decision", "audit_event", "notification")) {
            jdbc.execute("ALTER TABLE " + table + " RENAME TO unavailable_table");
            mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
            jdbc.execute("ALTER TABLE unavailable_table RENAME TO " + table);
        }
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '7'");
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenV6MigrationIsNotRecorded() throws Exception {
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '6'");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenRoleTableIsMissing() throws Exception {
        jdbc.execute("DROP TABLE role_assignment");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
    }

    @Test
    @Transactional
    void readinessIsDownWhenV2MigrationIsNotRecorded() throws Exception {
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '2'");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
    }

    @Test
    @Transactional
    void readinessIsDownWhenOAuthTableIsMissing() throws Exception {
        jdbc.execute("DROP TABLE oauth_identity");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenV4MigrationIsNotRecorded() throws Exception {
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '4'");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenV5MigrationIsNotRecorded() throws Exception {
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '5'");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @Transactional
    void readinessIsDownWhenV3MigrationIsNotRecorded() throws Exception {
        jdbc.update("UPDATE flyway_schema_history SET success = false WHERE version = '3'");
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
    }
}
