package com.fastbee.web.core.config;

import com.fastbee.common.config.RuoYiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.filters.OpenApiMethodFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI3文档只展示显式标记的方法，保持原文档暴露范围。 */
@Configuration
public class SwaggerConfig {
    @Autowired private RuoYiConfig ruoyiConfig;
    @Value("${swagger.pathMapping:}") private String pathMapping;
    @Bean public OpenAPI createRestApi() {
        OpenAPI api = new OpenAPI().info(new Info().title("FastBee物联网平台接口文档")
                .description("描述：FastBee物联网平台").contact(new Contact().name(ruoyiConfig.getName()))
                .version("版本号:" + ruoyiConfig.getVersion()))
                .components(new Components().addSecuritySchemes("Authorization", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer")))
                .addSecurityItem(new SecurityRequirement().addList("Authorization"));
        if (pathMapping != null && !pathMapping.isBlank()) api.addServersItem(new Server().url(pathMapping));
        return api;
    }
    @Bean public OpenApiMethodFilter documentedMethods() { return method -> method.isAnnotationPresent(Operation.class); }
}
