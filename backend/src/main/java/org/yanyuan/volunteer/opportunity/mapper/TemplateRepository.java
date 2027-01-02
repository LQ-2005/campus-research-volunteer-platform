package org.yanyuan.volunteer.opportunity.mapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.Template;

@Repository
public class TemplateRepository {
    private final JdbcTemplate jdbc;

    public TemplateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Snapshot(int version, boolean candidatePool, String consentNotice, String dataUsage,
                           String confidentiality, List<String> disclosureFields) {}

    public Snapshot findByOpportunity(UUID id) {
        return jdbc.query("""
                SELECT version, candidate_pool, consent_notice, data_use_notice, confidentiality_notice,
                       ARRAY(SELECT field_code FROM template_field
                             WHERE opportunity_id = t.opportunity_id AND purpose = 'DISCLOSE'
                             ORDER BY field_code) AS disclosure
                FROM template t WHERE t.opportunity_id = ?
                """, (rs, row) -> new Snapshot(rs.getInt("version"), rs.getBoolean("candidate_pool"),
                rs.getString("consent_notice"), rs.getString("data_use_notice"), rs.getString("confidentiality_notice"),
                List.of((String[]) rs.getArray("disclosure").getArray())), id).stream().findFirst()
                // V8 之前的活动可能没有实例模板，默认不披露任何字段。
                .orElseGet(() -> new Snapshot(1, false, null, null, null, List.of()));
    }

    public void save(UUID id, Template template, OpportunityCreateRequest request) {
        jdbc.update("""
                INSERT INTO template(opportunity_id, candidate_pool, consent_notice, data_use_notice, confidentiality_notice)
                VALUES (?, ?, ?, ?, ?)
                """, id, request.candidatePoolEnabled(), request.consentNotice(),
                request.dataUsage(), request.confidentiality());
        saveFields(id, template, request.disclosureFields());
    }

    public void updateRules(UUID id, boolean pool, List<String> retained, boolean narrowed) {
        jdbc.update("""
                INSERT INTO template(opportunity_id, candidate_pool) VALUES (?, ?)
                ON CONFLICT (opportunity_id) DO UPDATE SET candidate_pool = excluded.candidate_pool,
                    version = template.version + ?
                """, id, pool, narrowed ? 1 : 0);
        if (narrowed) {
            jdbc.update("""
                    DELETE FROM template_field WHERE opportunity_id = ? AND purpose = 'DISCLOSE'
                      AND NOT (field_code = ANY (?))
                    """, id, retained.toArray(String[]::new));
        }
    }

    public void saveSurvey(UUID id, Template template) {
        jdbc.update("INSERT INTO template(opportunity_id) VALUES (?)", id);
        saveFields(id, template, List.of());
    }

    private void saveFields(UUID id, Template template, List<String> disclosureFields) {
        var fields = new ArrayList<Object[]>();
        for (var field : template.fields()) {
            fields.add(new Object[]{id, "PUBLISH", field.key(), field.required(), field.label(), field.dataType().name()});
        }
        // 声明披露范围不等于要求报名人必填，提交协议只提供字段代码。
        for (String code : disclosureFields) {
            fields.add(new Object[]{id, "DISCLOSE", code, false, code, "STRING"});
        }
        jdbc.batchUpdate("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, ?, ?, ?, ?, ?)
                """, fields);
    }
}
