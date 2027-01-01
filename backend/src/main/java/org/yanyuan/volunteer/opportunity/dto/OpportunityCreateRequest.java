package org.yanyuan.volunteer.opportunity.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Schema(requiredProperties = {"type", "title", "description", "deadline", "schedules", "capacity", "applicationMode"})
public record OpportunityCreateRequest(
        @Schema(allowableValues = {"RESEARCH", "VOLUNTEER"}) String type,
        @Schema(maxLength = 120) String title, String description, Instant deadline, List<Schedule> schedules,
        @Schema(minimum = "1") Integer capacity, String eligibilityRequirements, String itemRequirements,
        List<String> disclosureFields, String consentNotice, String dataUsage, String confidentiality,
        boolean candidatePoolEnabled, @Schema(allowableValues = {"DIRECT", "REVIEW"}) String applicationMode) {

    @Schema(requiredProperties = {"startAt", "endAt"})
    public record Schedule(Instant startAt, Instant endAt, String location, Integer durationMinutes) {}

    // 不接受 Jackson 默认的数字、字符串、布尔值互转。归属、占用量、模板版本和审核状态均由服务端确定。
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static OpportunityCreateRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        var schedules = new ArrayList<Schedule>();
        for (var slot : array(body, "schedules")) {
            if (!slot.isObject()) throw new IllegalArgumentException();
            schedules.add(new Schedule(time(slot, "startAt"), time(slot, "endAt"),
                    text(slot, "location"), integer(slot, "durationMinutes")));
        }
        var disclosure = new ArrayList<String>();
        for (var field : array(body, "disclosureFields")) {
            if (!field.isTextual()) throw new IllegalArgumentException();
            disclosure.add(field.textValue());
        }
        var pool = body.get("candidatePoolEnabled");
        if (pool != null && !pool.isBoolean()) throw new IllegalArgumentException();
        return new OpportunityCreateRequest(text(body, "type"), text(body, "title"), text(body, "description"),
                time(body, "deadline"), List.copyOf(schedules), integer(body, "capacity"),
                text(body, "eligibilityRequirements"), text(body, "itemRequirements"), List.copyOf(disclosure),
                text(body, "consentNotice"), text(body, "dataUsage"), text(body, "confidentiality"),
                pool != null && pool.booleanValue(), text(body, "applicationMode"));
    }

    private static Iterable<JsonNode> array(JsonNode body, String key) {
        var value = body.get(key);
        if (value == null || value.isNull()) return List.of();
        if (!value.isArray()) throw new IllegalArgumentException();
        return value;
    }

    private static String text(JsonNode body, String key) {
        var value = body.get(key);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw new IllegalArgumentException();
        return value.textValue();
    }

    private static Integer integer(JsonNode body, String key) {
        var value = body.get(key);
        if (value == null || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToInt()) throw new IllegalArgumentException();
        return value.intValue();
    }

    private static Instant time(JsonNode body, String key) {
        String raw = text(body, key);
        if (raw == null || raw.isBlank()) return null;
        // 在校验前统一到 PostgreSQL timestamptz 的微秒精度。
        return OffsetDateTime.parse(raw).toInstant().truncatedTo(ChronoUnit.MICROS);
    }

    @Override public String toString() { return "OpportunityCreateRequest[redacted]"; }
}
