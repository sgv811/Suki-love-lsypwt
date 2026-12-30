package com.suki.server.module.identity.controller;

import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.dto.request.LoginRequest;
import com.suki.server.module.identity.dto.request.LogoutRequest;
import com.suki.server.module.identity.dto.request.RefreshRequest;
import com.suki.server.module.identity.service.ProfileService;
import org.springframework.web.bind.annotation.RequestAttribute;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.dto.response.TokensResponse;
import com.suki.server.framework.security.ClientIpResolver;
import com.suki.server.module.identity.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 注册、登录、令牌刷新与账号资料。
 */
@RestController
@RequestMapping(value = "/api/admin/auth", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(name = "后台认证", description = "管理员账号与会话。")
public class AdminAuthController
{
    private final AuthService authService;
    private final ProfileService profiles;
    private final ClientIpResolver ipResolver;

    @Operation(summary = "管理员登录", description = "验证账号和密码，返回访问令牌、刷新令牌及 UTC Unix 秒过期时间。")
    @ApiResponse(responseCode = "200", description = "登录成功")
    @ApiResponse(responseCode = "401", description = "账号或密码错误")
    @ApiResponse(responseCode = "429", description = "尝试次数过多")
    @PostMapping("/login")
    public ResponseEntity<TokensResponse> login(@RequestBody LoginRequest request, HttpServletRequest servlet)
    {
        return Responses.ok(authService.login(request.username(), request.password(), ipResolver.resolve(servlet), SessionPurpose.ADMIN));
    }

    @Operation(summary = "刷新后台令牌",
            description = "提交刷新令牌和一次操作生成的 UUID。60 秒内重试同一次请求时沿用原来的 requestId；成功后同时替换两种令牌。")
    @ApiResponse(responseCode = "200", description = "令牌已轮换")
    @ApiResponse(responseCode = "401", description = "REFRESH_INVALID，会话已过期或已撤销")
    @ApiResponse(responseCode = "409", description = "REFRESH_ALREADY_ROTATED，另一刷新请求已完成")
    @PostMapping("/refresh")
    public ResponseEntity<TokensResponse> refresh(@RequestBody RefreshRequest request)
    {
        return Responses.ok(authService.refresh(request.refreshToken(), request.requestId(), SessionPurpose.ADMIN));
    }

    @Operation(summary = "退出当前设备会话", description = "可提供访问令牌或在 JSON 中提交刷新令牌。退出可重复调用，成功返回 204。",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME))
    @ApiResponse(responseCode = "204", description = "当前会话已撤销")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) LogoutRequest request)
    {
        authService.logout(authorization, request == null ? null : request.refreshToken(), SessionPurpose.ADMIN);
        return Responses.noContent();
    }

    @GetMapping("/me")
    public ResponseEntity<ProfileResponse> me(@RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId)
    {
        return Responses.ok(profiles.profile(userId));
    }
}
