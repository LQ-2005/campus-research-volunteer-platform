package org.yanyuan.volunteer.opportunity.mapper;

import java.util.ArrayList;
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

    public void save(UUID id, Template template, OpportunityCreateRequest request) {
        jdbc.update("""
                INSERT INTO template(opportunity_id, candidate_pool, consent_notice, data_use_notice, confidentiality_notice)
                VALUES (?, ?, ?, ?, ?)
                """, id, request.candidatePoolEnabled(), request.consentNotice(),
                request.dataUsage(), request.confidentiality());
        var fields = new ArrayList<Object[]>();
        for (var field : template.fields()) {
            fields.add(new Object[]{id, "PUBLISH", field.key(), field.required(), field.label(), field.dataType().name()});
        }
        // 声明披露范围不等于要求报名人必填，提交协议只提供字段代码。
        for (String code : request.disclosureFields()) {
            fields.add(new Object[]{id, "DISCLOSE", code, false, code, "STRING"});
        }
        jdbc.batchUpdate("""
                INSERT INTO template_field(opportunity_id, purpose, field_code, required, label, data_type)
                VALUES (?, ?, ?, ?, ?, ?)
                """, fields);
    }
}
