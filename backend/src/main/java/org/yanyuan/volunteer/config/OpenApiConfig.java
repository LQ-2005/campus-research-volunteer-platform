package org.yanyuan.volunteer.config;

import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {
    @Bean
    OpenApiCustomizer registrationDocumentation() {
        return api -> {
            api.info(new Info().title("研愿已实现接口").version("v0.1"));
            var request = api.getComponents().getSchemas().get("RegisterRequest");
            if (request != null && request.getProperties() != null) {
                if (request.getProperties().get("password") instanceof Schema<?> password) {
                    // Java 的 (?s) 和 Unicode 类不能直接交给 Swagger UI 的 JS 正则引擎。
                    password.setPattern(null);
                    password.setMinLength(8);
                }
            }
        };
    }
}
