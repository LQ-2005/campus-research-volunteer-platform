package org.yanyuan.volunteer;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.dao.DataAccessException;

class OpportunityMigrationTest {
    private String schema;
    private DriverManagerDataSource source;
    private JdbcTemplate jdbc;
    private JdbcTemplate root;
    private UUID owner;

    @BeforeEach
    void createIsolatedSchema() {
        String url = System.getenv().getOrDefault("SPRING_DATASOURCE_URL", "jdbc:postgresql://localhost:5432/campus");
        String user = System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "campus");
        String password = System.getenv("DB_PASSWORD");
        root = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE SCHEMA " + schema);
        source = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema, user, password);
        jdbc = new JdbcTemplate(source);
    }

    @AfterEach
    void dropOnlyTestSchema() {
        if (schema != null && schema.matches("migration_test_[a-f0-9]{32}")) {
            root.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration").target(target).load();
    }

    private void addOwner() {
        owner = UUID.randomUUID();
        jdbc.update("INSERT INTO account(id) VALUES (?)", owner);
    }

    private UUID insert(String kind, Integer capacity, Integer occupied, String mode, String title) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO opportunity(id, owner_id, kind, title, description, deadline_at, capacity, occupied, application_mode)
                VALUES (?, ?, ?, ?, 'test', CURRENT_TIMESTAMP + INTERVAL '1 day', ?, ?, ?)
                """, id, owner, kind, title, capacity, occupied, mode);
        return id;
    }

    @Test
    void upgradeFromV11PreservesApplicationsAndRequiresEncryptedPhone() {
        flyway("11").migrate();
        addOwner();
        UUID id = insert("VOLUNTEER", 5, 1, "DIRECT", "原有活动");
        UUID application = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version)
                VALUES (?, ?, ?, 'CONFIRMED', 1)
                """, application, id, owner);
        var upgrade = flyway("12");
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "INSERT INTO application_value(application_id, field_code, value_text) VALUES (?, 'phone', 'test')",
                application));
        jdbc.update("INSERT INTO application_value(application_id, field_code, encrypted_value) VALUES (?, 'phone', ?)",
                application, new byte[]{1});
    }

    @Test
    void upgradeFromV9PreservesActivitiesAndAllowsOnlyOneActiveApplication() {
        flyway("9").migrate();
        addOwner();
        UUID id = insert("VOLUNTEER", 5, 0, "DIRECT", "原有活动");
        var upgrade = flyway("10");
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        String sql = """
                INSERT INTO application(id, opportunity_id, participant_id, status, template_version)
                VALUES (?, ?, ?, ?, 1)
                """;
        jdbc.update(sql, UUID.randomUUID(), id, owner, "INVALIDATED");
        jdbc.update(sql, UUID.randomUUID(), id, owner, "PENDING");
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, UUID.randomUUID(), id, owner, "CONFIRMED"));
    }

    @Test
    void upgradeToV9PreservesActivitiesAndEnforcesSurveyEntryOwnership() {
        flyway("8").migrate();
        addOwner();
        UUID id = insert("SURVEY", null, 0, null, "原有问卷");
        var upgrade = flyway("9");
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        assertEquals("原有问卷", jdbc.queryForObject("SELECT title FROM opportunity WHERE id = ?", String.class, id));
        String sql = "INSERT INTO survey_entry(opportunity_id, url, audience) VALUES (?, 'https://example.org', '{}')";
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, UUID.randomUUID()));
        jdbc.update(sql, id);
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, id));
    }

    @Test
    void upgradeToV8PreservesExistingActivityAndEnforcesTemplateConstraints() {
        flyway("7").migrate();
        addOwner();
        UUID id = insert("VOLUNTEER", 5, 1, "DIRECT", "原有活动");
        var upgrade = flyway("8");
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id = ?", Integer.class, id));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "INSERT INTO template(opportunity_id, version) VALUES (?, 0)", id));
        jdbc.update("INSERT INTO template(opportunity_id) VALUES (?)", id);
        String sql = "INSERT INTO template_field(opportunity_id, purpose, field_code, label, data_type) "
                + "VALUES (?, ?, 'title', '名称', 'STRING')";
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, id, "UNKNOWN"));
        jdbc.update(sql, id, "PUBLISH");
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, id, "PUBLISH"));
    }

    @Test
    void upgradeToV7PreservesPendingApplicationAndIsRepeatable() {
        flyway("6").migrate();
        addOwner();
        UUID request = UUID.randomUUID();
        jdbc.update("INSERT INTO organizer_request(id, applicant_id, description) VALUES (?, ?, '历史申请')",
                request, owner);
        var upgrade = flyway("7");
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        assertEquals("历史申请", jdbc.queryForObject("""
                SELECT description FROM organizer_request
                WHERE id = ? AND applicant_id = ? AND status = 'PENDING'
                """, String.class, request, owner));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM decision", Integer.class));
    }

    @Test
    void freshDatabaseEnforcesKindCapacityAndTitle() {
        flyway("3").migrate();
        addOwner();
        UUID survey = insert("SURVEY", null, 0, null, "问卷");
        assertEquals("DRAFT", jdbc.queryForObject("SELECT status FROM opportunity WHERE id = ?", String.class, survey));
        insert("RESEARCH", 2, 2, "DIRECT", "a".repeat(120));
        insert("VOLUNTEER", 2, 0, "REVIEW", "志愿");
        assertThrows(DataAccessException.class, () -> insert("SURVEY", 1, 0, null, "bad"));
        assertThrows(DataAccessException.class, () -> insert("SURVEY", null, 1, null, "bad"));
        assertThrows(DataAccessException.class, () -> insert("SURVEY", null, 0, "REVIEW", "bad"));
        assertThrows(DataAccessException.class, () -> insert("RESEARCH", null, 0, "DIRECT", "bad"));
        assertThrows(DataAccessException.class, () -> insert("RESEARCH", 2, 0, null, "bad"));
        assertThrows(DataAccessException.class, () -> insert("RESEARCH", 0, 0, "DIRECT", "bad"));
        assertThrows(DataAccessException.class, () -> insert("VOLUNTEER", 2, 3, "REVIEW", "bad"));
        assertThrows(DataAccessException.class, () -> insert("VOLUNTEER", 2, -1, "REVIEW", "bad"));
        assertThrows(DataAccessException.class, () -> insert("RESEARCH", 2, 0, "OTHER", "bad"));
        assertThrows(DataAccessException.class, () -> insert("OTHER", null, 0, null, "bad"));
        assertThrows(DataAccessException.class, () -> insert("RESEARCH", 2, 0, "DIRECT", "a".repeat(121)));
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE opportunity SET occupied=1 WHERE id=?", survey));
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM opportunity", Integer.class));
    }

    @Test
    void upgradesV2PreservingDataAndRejectsDuplicateSchedules() {
        flyway("2").migrate();
        addOwner();
        UUID activity = insert("RESEARCH", 2, 1, "REVIEW", "已有活动");
        flyway("3").migrate();
        assertEquals("RECRUITING", jdbc.queryForObject("SELECT status FROM opportunity WHERE id=?", String.class, activity));
        assertEquals(1, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id=?", Integer.class, activity));
        UUID another = insert("VOLUNTEER", 1, 0, "DIRECT", "其他活动");
        String sql = "INSERT INTO schedule(id, opportunity_id, starts_at, ends_at) VALUES (?, ?, '2027-01-01T10:00:00Z', '2027-01-01T11:00:00Z')";
        jdbc.update(sql, UUID.randomUUID(), activity);
        assertThrows(DataAccessException.class, () -> jdbc.update(sql, UUID.randomUUID(), activity));
        jdbc.update(sql, UUID.randomUUID(), another);
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE schedule SET ends_at=starts_at WHERE opportunity_id=?", activity));
        insert("SURVEY", null, 0, null, "升级后问卷");
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class));
    }

    @Test
    void invalidLegacyDataRollsBackMigrationWithoutRewritingIt() {
        flyway("2").migrate();
        addOwner();
        UUID bad = insert("RESEARCH", 1, 2, "REVIEW", "旧超额数据");
        assertThrows(RuntimeException.class, () -> flyway("3").migrate());
        assertEquals(2, jdbc.queryForObject("SELECT occupied FROM opportunity WHERE id=?", Integer.class, bad));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class));
        jdbc.update("UPDATE opportunity SET occupied=1 WHERE id=?", bad);
        flyway("3").migrate();
        flyway("3").validate();
    }
}
