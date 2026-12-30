package com.suki.server.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger / OpenAPI 文档配置。
 */
@Configuration
public class OpenApiConfig
{
    public static final String SECURITY_SCHEME = "AppAccessToken";

    @Bean
    OpenAPI sukiOpenApi()
    {
        return new OpenAPI()
                .info(new Info().title("Suki App 后端接口")
                        .description("恋爱记录 App（SukiLog、情侣空间、恋爱相册）使用的接口。错误响应统一为 {\"code\":\"错误码\",\"message\":\"中文提示\"}。")
                        .version("2.0.0"))
                .components(new Components().addSecuritySchemes(SECURITY_SCHEME,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .bearerFormat("JWT").description("登录接口返回的 accessToken")));
    }
}