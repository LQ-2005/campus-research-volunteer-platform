package org.yanyuan.volunteer.opportunity.dto;

import java.util.List;

public record Template(OpportunityType type, List<TemplateField> fields, boolean requiresConsentNotice,
                       boolean candidatePoolDefault, String applicationModeDefault) {
    public enum OpportunityType { RESEARCH, VOLUNTEER, SURVEY }
    public enum DataType { STRING, TEXT, DATE, NUMBER, ENUM, BOOLEAN }

    public record TemplateField(String key, String label, DataType dataType, boolean required,
                                boolean visibleToOrganizer, List<String> options) {}
}
