package com.ruoyi.web.config;

import com.ruoyi.web.controller.media.SukiMediaController;
import com.ruoyi.web.controller.suki.SukiAppController;
import com.ruoyi.web.controller.suki.SukiHealthController;
import com.ruoyi.web.controller.suki.SukiLogController;
import com.ruoyi.web.controller.system.SysLoginController;
import com.ruoyi.web.controller.system.SysRegisterController;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;

@Configuration
public class OpenApiConfig
{
    private static final String MEDIA_TOKEN = "MediaToken";
    private static final String ADMIN_SESSION = "AdminSession";

    @Bean
    OpenAPI sukiOpenApi()
    {
        return new OpenAPI()
                .info(new Info().title("Suki 后端接口").version("1.0.0")
                        .description("管理端使用 Shiro 会话。SukiLog 文件上传和下载使用独立 Bearer Token。"))
                .components(new Components()
                        .addSchemas("MediaError", new ObjectSchema().addProperty("message", new StringSchema())
                                .required(List.of("message")))
                        .addSecuritySchemes(ADMIN_SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE).name("JSESSIONID")
                                .description("登录管理端后获得的会话 Cookie。"))
                        .addSecuritySchemes(MEDIA_TOKEN, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").description("后端 suki.media.token 的值。"))
                        .addSecuritySchemes(SukiAppController.APP_TOKEN, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").description("App 登录或刷新后取得的访问令牌。")));
    }

    @Bean
    OpenApiCustomizer documentLogout()
    {
        // 退出由 Shiro 过滤器处理，没有 Spring MVC 控制器映射。
        return api -> api.path("/logout", new PathItem().get(new Operation()
                .operationId("logout")
                .addTagsItem("管理端会话")
                .summary("退出管理端")
                .description("结束当前管理端登录会话并跳转到登录页。")
                .addSecurityItem(new SecurityRequirement().addList(ADMIN_SESSION))
                .responses(new ApiResponses().addApiResponse("302",
                        new ApiResponse().description("清除会话并重定向至登录页")))));
    }

    @Bean
    OperationCustomizer documentAuthentication()
    {
        return (operation, handler) ->
        {
            Class<?> controller = handler.getBeanType();
            if (controller == SukiMediaController.class)
            {
                SecurityRequirement bearer = new SecurityRequirement().addList(MEDIA_TOKEN);
                operation.setSecurity("status".equals(handler.getMethod().getName())
                        ? List.of(bearer, new SecurityRequirement()) : List.of(bearer));
                operation.getResponses().forEach((code, response) ->
                {
                    if (code.startsWith("4") || code.startsWith("5"))
                    {
                        response.setContent(new Content().addMediaType("application/json",
                                new MediaType().schema(new Schema<>().$ref("#/components/schemas/MediaError"))));
                    }
                });
            }
            else if (controller == SukiAppController.class)
            {
                if (operation.getSecurity() != null && !operation.getSecurity().isEmpty())
                {
                    operation.getResponses().putIfAbsent("401", appError("访问令牌无效或已过期"));
                    if ("logout".equals(handler.getMethod().getName()))
                    {
                        operation.addSecurityItem(new SecurityRequirement());
                    }
                }
                if (!"me".equals(handler.getMethod().getName()))
                {
                    operation.getResponses().putIfAbsent("400", appError("请求体或字段格式错误"));
                }
            }
            else if (controller == SukiLogController.class)
            {
                operation.getResponses().putIfAbsent("400", appError("日期、UUID 或请求参数无效"));
                operation.getResponses().putIfAbsent("401", appError("访问令牌无效或已过期"));
                operation.getResponses().putIfAbsent("403", appError("当前账号尚未绑定情侣空间"));
                operation.getResponses().putIfAbsent("503", appError("依赖服务暂时不可用或 OSS 尚未配置"));
                operation.getResponses().forEach((code, response) ->
                {
                    if (code.startsWith("4") || code.startsWith("5"))
                    {
                        response.setContent(appError(response.getDescription()).getContent());
                    }
                });
            }
            else if (controller != SysLoginController.class && controller != SysRegisterController.class
                    && controller != SukiHealthController.class)
            {
                operation.addSecurityItem(new SecurityRequirement().addList(ADMIN_SESSION));
                RequiresPermissions permissions = AnnotatedElementUtils.findMergedAnnotation(
                        handler.getMethod(), RequiresPermissions.class);
                if (permissions != null)
                {
                    operation.addExtension("x-shiro-permissions", List.of(permissions.value()));
                }
            }
            return operation;
        };
    }

    private ApiResponse appError(String description)
    {
        return new ApiResponse().description(description).content(new Content().addMediaType("application/json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorBody"))));
    }
}
