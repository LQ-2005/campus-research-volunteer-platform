package org.yanyuan.volunteer.opportunity;

import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component("opportunitySchema")
public class OpportunitySchemaHealthIndicator extends AbstractHealthIndicator {
    private final JdbcTemplate jdbc;

    public OpportunitySchemaHealthIndicator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        // Flyway can create its history table even when no migration was packaged.
        Boolean ready = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '1' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '2' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '3' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '4' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '5' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '6' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '7' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '8' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '9' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '10' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '11' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '12' AND success
                ) AND EXISTS (
                    SELECT 1 FROM flyway_schema_history WHERE version = '13' AND success
                ) AND to_regclass('organizer_request') IS NOT NULL
                  AND to_regclass('application_value') IS NOT NULL
                  AND to_regclass('disclosure') IS NOT NULL
                  AND to_regclass('disclosure_field') IS NOT NULL
                  AND to_regclass('idempotency_record') IS NOT NULL
                  AND to_regclass('mail_outbox') IS NOT NULL
                  AND to_regclass('promotion_event') IS NOT NULL
                  AND to_regclass('decision_opportunity') IS NOT NULL
                  AND to_regclass('application') IS NOT NULL
                  AND to_regclass('invitation') IS NOT NULL
                  AND to_regclass('waitlist_entry') IS NOT NULL
                  AND to_regclass('waitlist_consent') IS NOT NULL
                  AND to_regclass('waitlist_field') IS NOT NULL
                  AND to_regclass('survey_entry') IS NOT NULL
                  AND to_regclass('template') IS NOT NULL
                  AND to_regclass('template_field') IS NOT NULL
                  AND to_regclass('decision') IS NOT NULL
                  AND to_regclass('audit_event') IS NOT NULL
                  AND to_regclass('notification') IS NOT NULL
                  AND to_regclass('profile') IS NOT NULL
                  AND to_regclass('profile_tag') IS NOT NULL
                  AND to_regclass('availability') IS NOT NULL
                  AND to_regclass('account') IS NOT NULL
                  AND to_regclass('opportunity') IS NOT NULL
                  AND to_regclass('schedule') IS NOT NULL
                  AND to_regclass('role_assignment') IS NOT NULL
                  AND to_regclass('oauth_identity') IS NOT NULL
                """, Boolean.class);
        if (Boolean.TRUE.equals(ready)) {
            builder.up();
        } else {
            builder.down();
        }
    }
}
