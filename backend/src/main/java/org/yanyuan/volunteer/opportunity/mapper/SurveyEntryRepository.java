package org.yanyuan.volunteer.opportunity.mapper;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SurveyEntryRepository {
    private final JdbcTemplate jdbc;

    public SurveyEntryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Entry(String url, String audience) {
        @Override public String toString() { return "Entry[redacted]"; }
    }

    public void save(UUID id, String url, String audience) {
        jdbc.update("INSERT INTO survey_entry(opportunity_id, url, audience) VALUES (?, ?, ?)", id, url, audience);
    }

    public Optional<Entry> findByOpportunity(UUID id) {
        return jdbc.query("SELECT url, audience FROM survey_entry WHERE opportunity_id = ?",
                (rs, row) -> new Entry(rs.getString("url"), rs.getString("audience")), id).stream().findFirst();
    }
}
