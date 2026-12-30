package org.yanyuan.volunteer.account.dto;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;

public record RegisterRequest(
        @NotNull(message = "请填写邮箱")
        @Size(min = 4, max = 32, message = "邮箱长度须为 4 至 32 个字符")
        @Email(message = "请填写有效的邮箱地址")
        @Schema(description = "登录邮箱，去除首尾空白并转小写", example = "student@example.org")
        String accountName,
        @NotNull(message = "请填写密码")
        @Pattern(regexp = "(?s)(?=.*\\p{L})(?=.*\\p{Nd}).{8,}",
                message = "密码至少 8 个字符，须包含字母和数字")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(description = "至少 8 位，包含字母和数字", format = "password", example = "Example12345")
        String password,
        @Size(max = 100, message = "昵称最多 100 个字符")
        @Schema(description = "可选昵称，空白视为未设置")
        String displayName) {

    public RegisterRequest {
        if (displayName != null) {
            displayName = displayName.isBlank() ? null : displayName.strip();
        }
        if (accountName != null) {
            accountName = accountName.strip().toLowerCase(Locale.ROOT);
        }
    }

    // 避免将 JSON 数字或布尔值自动转换成账号、密码或显示名。
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static RegisterRequest fromJson(JsonNode body) {
        if (!body.isObject()) {
            throw new IllegalArgumentException("注册请求必须是对象");
        }
        return new RegisterRequest(text(body, "accountName"), text(body, "password"), text(body, "displayName"));
    }

    private static String text(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("字段必须为字符串");
        }
        return value.textValue();
    }

    @Override
    public String toString() {
        return "RegisterRequest[redacted]";
    }
}
