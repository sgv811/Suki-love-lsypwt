package com.suki.server.module.identity.controller;

import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.dto.request.LoginRequest;
import com.suki.server.module.identity.dto.request.LogoutRequest;
import com.suki.server.module.identity.dto.request.RefreshRequest;
import com.suki.server.module.identity.dto.request.RegisterRequest;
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
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(name = "Suki App 登录与绑定", description = "App 账号、令牌与情侣空间绑定。")
public class AuthController
{
    private final AuthService authService;
    private final ClientIpResolver ipResolver;

    @Operation(summary = "注册 App 账号", description = "填写账号和非空密码。昵称默认为账号，注册成功后可直接登录。")
    @ApiResponse(responseCode = "201", description = "账号已创建")
    @ApiResponse(responseCode = "409", description = "用户名已注册")
    @ApiResponse(responseCode = "429", description = "注册尝试次数过多")
    @PostMapping("/auth/register")
    public ResponseEntity<Void> register(@RequestBody RegisterRequest request, HttpServletRequest servlet)
    {
        authService.register(request.username(), request.password(), ipResolver.resolve(servlet));
        return Responses.created();
    }

    @Operation(summary = "App 账号登录", description = "验证账号和密码，返回令牌、到期时间及账号资料。")
    @ApiResponse(responseCode = "200", description = "登录成功")
    @ApiResponse(responseCode = "401", description = "账号或密码错误")
    @ApiResponse(responseCode = "429", description = "尝试次数过多")
    @PostMapping("/auth/login")
    public ResponseEntity<TokensResponse> login(@RequestBody LoginRequest request, HttpServletRequest servlet)
    {
        return Responses.ok(authService.login(request.username(), request.password(), ipResolver.resolve(servlet), SessionPurpose.APP));
    }

    @Operation(summary = "无感刷新 App 令牌",
            description = "提交刷新令牌和一次操作生成的 UUID。60 秒内重试同一次请求时沿用原来的 requestId；成功后同时替换两种令牌。")
    @ApiResponse(responseCode = "200", description = "令牌已轮换")
    @ApiResponse(responseCode = "401", description = "REFRESH_INVALID，会话已过期或已撤销")
    @ApiResponse(responseCode = "409", description = "REFRESH_ALREADY_ROTATED，另一刷新请求已完成")
    @PostMapping("/auth/refresh")
    public ResponseEntity<TokensResponse> refresh(@RequestBody RefreshRequest request)
    {
        return Responses.ok(authService.refresh(request.refreshToken(), request.requestId(), SessionPurpose.APP));
    }

    @Operation(summary = "退出当前设备会话", description = "可提供访问令牌或在 JSON 中提交刷新令牌。退出可重复调用，成功返回 204。",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME))
    @ApiResponse(responseCode = "204", description = "当前会话已撤销")
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) LogoutRequest request)
    {
        authService.logout(authorization, request == null ? null : request.refreshToken(), SessionPurpose.APP);
        return Responses.noContent();
    }

    @Operation(summary = "查询自己的 App 账号", description = "返回当前账号及情侣空间 ID，未绑定时情侣空间 ID 为空。",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME))
    @ApiResponse(responseCode = "200", description = "当前账号和绑定状态")
    @ApiResponse(responseCode = "401", description = "访问令牌无效，或账号已停用")
    @GetMapping("/auth/me")
    public ResponseEntity<ProfileResponse> me(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        return Responses.ok(authService.me(authorization));
    }
}
