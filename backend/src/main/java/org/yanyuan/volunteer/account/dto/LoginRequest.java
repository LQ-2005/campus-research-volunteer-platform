package org.yanyuan.volunteer.account.dto;

import java.util.Locale;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotNull(message = "请填写邮箱")
        @Size(min = 4, max = 32, message = "邮箱长度须为 4 至 32 个字符")
        @Email(message = "请填写有效的邮箱地址")
        String accountName,
        @NotNull(message = "请填写密码")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(format = "password")
        String password) {

    public LoginRequest {
        if (accountName != null) {
            accountName = accountName.strip().toLowerCase(Locale.ROOT);
        }
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static LoginRequest fromJson(JsonNode body) {
        if (!body.isObject()) {
            throw new IllegalArgumentException("登录请求必须是对象");
        }
        return new LoginRequest(text(body, "accountName"), text(body, "password"));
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
        return "LoginRequest[redacted]";
    }
}
