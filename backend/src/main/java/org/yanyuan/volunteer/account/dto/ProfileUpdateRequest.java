package org.yanyuan.volunteer.account.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;
import java.util.stream.StreamSupport;

public record ProfileUpdateRequest(Profile.Basic basic, List<String> interests, List<String> skills,
                                   List<Window> availability) {
    public record Window(@Schema(format = "date-time") String startAt,
                         @Schema(format = "date-time") String endAt, Boolean available) {}

    // 只提取允许写入的字段，避免把数字、布尔值等自动转换为文本。
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static ProfileUpdateRequest fromJson(JsonNode body) {
        if (!body.isObject()) throw new IllegalArgumentException();
        JsonNode b = body.path("basic");
        if (!b.isMissingNode() && !b.isNull() && !b.isObject()) throw new IllegalArgumentException();
        Profile.Basic basic = b.isObject() ? new Profile.Basic(
                text(b.get("studentNo")), text(b.get("name")), text(b.get("phone")),
                text(b.get("className")), text(b.get("grade")), text(b.get("major"))) : null;
        return new ProfileUpdateRequest(basic, array(body.get("interests"), ProfileUpdateRequest::text),
                array(body.get("skills"), ProfileUpdateRequest::text),
                array(body.get("availability"), ProfileUpdateRequest::window));
    }

    private static Window window(JsonNode node) {
        if (node.isNull()) return null;
        if (!node.isObject()) throw new IllegalArgumentException();
        JsonNode flag = node.get("available");
        if (flag != null && !flag.isNull() && !flag.isBoolean()) throw new IllegalArgumentException();
        return new Window(text(node.get("startAt")), text(node.get("endAt")),
                flag == null || flag.isNull() ? null : flag.booleanValue());
    }

    private static String text(JsonNode value) {
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw new IllegalArgumentException();
        return value.textValue();
    }

    private static <T> List<T> array(JsonNode node, Function<JsonNode, T> convert) {
        if (node == null || node.isNull()) return null;
        if (!node.isArray()) throw new IllegalArgumentException();
        return StreamSupport.stream(node.spliterator(), false).map(convert).toList();
    }

    @Override public String toString() { return "ProfileUpdateRequest[redacted]"; }
}
