package com.chainstore.app.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 接口文档按端分组：{@code /v3/api-docs/platform}、{@code /v3/api-docs/merchant}、{@code /v3/api-docs/mall}。 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    private static final String BEARER = "bearer";

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("chain-store-saas API").version("v1")
                        .description("统一响应体 {code,msg,data,traceId}；接口规范见 docs/architecture/api-conventions.md"))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    public GroupedOpenApi platformApi() {
        return GroupedOpenApi.builder().group("platform").displayName("平台后台").pathsToMatch("/api/platform/**").build();
    }

    @Bean
    public GroupedOpenApi merchantApi() {
        return GroupedOpenApi.builder().group("merchant").displayName("商户后台").pathsToMatch("/api/merchant/**").build();
    }

    @Bean
    public GroupedOpenApi mallApi() {
        return GroupedOpenApi.builder().group("mall").displayName("C 端商城").pathsToMatch("/api/mall/**").build();
    }
}
