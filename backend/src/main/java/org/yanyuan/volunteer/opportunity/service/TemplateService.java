package org.yanyuan.volunteer.opportunity.service;

import static org.yanyuan.volunteer.opportunity.dto.Template.DataType.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.opportunity.dto.OpportunityCreateRequest;
import org.yanyuan.volunteer.opportunity.dto.Template;
import org.yanyuan.volunteer.opportunity.dto.Template.DataType;
import org.yanyuan.volunteer.opportunity.dto.Template.OpportunityType;
import org.yanyuan.volunteer.opportunity.dto.Template.TemplateField;

@Service
public class TemplateService {
    private static final Map<OpportunityType, Template> TEMPLATES = Map.of(
            OpportunityType.RESEARCH, activity(OpportunityType.RESEARCH),
            OpportunityType.VOLUNTEER, activity(OpportunityType.VOLUNTEER),
            OpportunityType.SURVEY, new Template(OpportunityType.SURVEY, List.of(
                    field("title", "问卷名称", STRING, true),
                    field("description", "问卷说明", TEXT, false),
                    field("deadline", "截止时间", DATE, true),
                    field("audience", "目标人群", TEXT, true),
                    field("confirmAllAudience", "确认面向全体参与者", BOOLEAN, false),
                    field("surveyUrl", "外部问卷链接", STRING, true)
            ), false, false, "REVIEW"));

    private final AuthService auth;

    public TemplateService(AuthService auth) {
        this.auth = auth;
    }

    @Transactional(readOnly = true)
    public Template getTemplate(String token, String type) {
        auth.current(token);
        OpportunityType kind;
        try {
            kind = OpportunityType.valueOf(type);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTypeException();
        }
        Template template = TEMPLATES.get(kind);
        if (template == null) throw new TemplateNotFoundException();
        return template;
    }

    public Template validate(OpportunityCreateRequest request) {
        if (!"RESEARCH".equals(request.type()) && !"VOLUNTEER".equals(request.type())) {
            throw new InvalidFieldException("type");
        }
        var template = TEMPLATES.get(OpportunityType.valueOf(request.type()));
        checkText(request.title(), "title", true, 120);
        checkText(request.description(), "description", true, Integer.MAX_VALUE);
        if (request.deadline() == null) throw new InvalidFieldException("deadline");
        if (request.schedules().isEmpty()) throw new InvalidFieldException("schedules");
        if (request.capacity() == null || request.capacity() < 1) throw new InvalidFieldException("capacity");
        if (!"DIRECT".equals(request.applicationMode()) && !"REVIEW".equals(request.applicationMode())) {
            throw new InvalidFieldException("applicationMode");
        }
        checkText(request.eligibilityRequirements(), "eligibilityRequirements", false, Integer.MAX_VALUE);
        checkText(request.itemRequirements(), "itemRequirements", false, Integer.MAX_VALUE);
        checkText(request.consentNotice(), "consentNotice", template.requiresConsentNotice(), Integer.MAX_VALUE);
        checkText(request.dataUsage(), "dataUsage", template.requiresConsentNotice(), Integer.MAX_VALUE);
        checkText(request.confidentiality(), "confidentiality", template.requiresConsentNotice(), Integer.MAX_VALUE);
        var codes = new HashSet<String>();
        for (String code : request.disclosureFields()) {
            checkText(code, "disclosureFields", true, 64);
            if (!code.equals(code.strip()) || !codes.add(code)) throw new InvalidFieldException("disclosureFields");
        }
        return template;
    }

    private static void checkText(String text, String field, boolean required, int maxLength) {
        if (required && (text == null || text.isBlank())) throw new InvalidFieldException(field);
        if (text != null && (text.indexOf(0) >= 0 || text.codePointCount(0, text.length()) > maxLength)) {
            throw new InvalidFieldException(field);
        }
    }

    public static class InvalidFieldException extends RuntimeException {
        private final String field;

        InvalidFieldException(String field) { this.field = field; }
        public String field() { return field; }
    }

    private static Template activity(OpportunityType type) {
        boolean research = type == OpportunityType.RESEARCH;
        var fields = new ArrayList<>(List.of(
                field("title", "活动名称", STRING, true),
                field("description", "活动描述", TEXT, true),
                field("deadline", "报名截止时间", DATE, true),
                field("schedules", "活动时段（开始和结束时间）", DATE, true),
                field("schedules.location", "时段地点", STRING, false),
                field("schedules.durationMinutes", "时长（分钟）", NUMBER, false),
                field("capacity", "活动名额", NUMBER, true),
                field("eligibilityRequirements", "资格要求", TEXT, false),
                field("itemRequirements", "物品要求", TEXT, false),
                field("disclosureFields", "报名需披露的字段", TEXT, false),
                field("candidatePoolEnabled", "启用匿名候选池", BOOLEAN, false),
                field("applicationMode", "报名确认模式", ENUM, true, "DIRECT", "REVIEW")
        ));
        if (research) {
            fields.add(field("consentNotice", "知情同意说明", TEXT, true));
            fields.add(field("dataUsage", "数据用途", TEXT, true));
            fields.add(field("confidentiality", "保密要求", TEXT, true));
        }
        return new Template(type, List.copyOf(fields), research, false, "REVIEW");
    }

    // 这里仅定义组织者填写的发布字段，不包含或授权披露参与者个人信息。
    private static TemplateField field(String key, String label, DataType dataType, boolean required, String... options) {
        return new TemplateField(key, label, dataType, required, true, List.of(options));
    }

    public static class InvalidTypeException extends RuntimeException {}
    public static class TemplateNotFoundException extends RuntimeException {}
}
