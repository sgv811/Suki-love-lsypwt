package com.ruoyi.web.controller.suki;

import com.ruoyi.common.annotation.Anonymous;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Anonymous
@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Suki App 登录与绑定")
@ApiResponse(responseCode = "503", description = "登录服务暂时不可用，保留本地会话并稍后重试",
        content = @Content(schema = @Schema(implementation = SukiAppController.ErrorBody.class)))
public class SukiAppController
{
    public static final String APP_TOKEN = "AppAccessToken";

    private final SukiAccounts accounts;
    private final SukiSessions sessions;
    SukiAppController(SukiAccounts accounts, SukiSessions sessions)
    {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @Operation(summary = "注册 App 账号", description = "填写账号和非空密码。昵称默认为账号，注册成功后可直接登录。")
    @ApiResponse(responseCode = "201", description = "账号已创建")
    @ApiResponse(responseCode = "409", description = "用户名已注册",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "429", description = "注册尝试次数过多",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @PostMapping("/auth/register")
    public ResponseEntity<Void> register(@RequestBody Registration request, HttpServletRequest servlet)
    {
        String username = normalizedUsername(request.username());
        validatePassword(request.password());
        sessions.limit("register-ip", servlet.getRemoteAddr(), 12, 600);
        accounts.register(username, request.password());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).build();
    }

    @Operation(summary = "App 账号登录", description = "验证预建账号和密码，返回访问令牌、刷新令牌及 UTC Unix 秒过期时间。")
    @ApiResponse(responseCode = "200", description = "登录成功", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "账号或密码错误",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "429", description = "尝试次数过多",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @PostMapping("/auth/login")
    public ResponseEntity<SukiSessions.Tokens> login(@RequestBody Login request, HttpServletRequest servlet)
    {
        String username = normalizedUsername(request.username());
        validatePassword(request.password());
        sessions.limit("login-ip", servlet.getRemoteAddr(), 30, 600);
        sessions.limit("login-account", username, 8, 600);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sessions.create(accounts.authenticate(username, request.password())));
    }

    @Operation(summary = "无感刷新 App 令牌", description = """
            提交刷新令牌和一次操作生成的 UUID。60 秒内重试同一次请求时，沿用原来的 requestId。
            成功后同时替换两种令牌。收到 409 时等待同设备正在执行的刷新结果。
            """)
    @ApiResponse(responseCode = "200", description = "令牌已轮换", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "REFRESH_INVALID，会话已过期或已撤销",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "409", description = "REFRESH_ALREADY_ROTATED，另一刷新请求已完成",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @PostMapping("/auth/refresh")
    public ResponseEntity<SukiSessions.Tokens> refresh(@RequestBody Refresh request)
    {
        if (request.requestId() == null) throw badRequest("必须提供刷新请求 UUID");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sessions.refresh(request.refreshToken(), request.requestId()));
    }

    @Operation(summary = "退出当前设备会话", description = "可提供访问令牌或在 JSON 中提交刷新令牌。退出可重复调用，成功返回 204。",
            security = @SecurityRequirement(name = APP_TOKEN))
    @ApiResponse(responseCode = "204", description = "当前会话已撤销")
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(
            @Parameter(hidden = true)
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) Logout request)
    {
        sessions.logout(authorization, request == null ? null : request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "查询自己的 App 账号", description = "返回当前账号及情侣空间 ID，未绑定时情侣空间 ID 为空。",
            security = @SecurityRequirement(name = APP_TOKEN))
    @ApiResponse(responseCode = "200", description = "当前账号和绑定状态", useReturnTypeSchema = true)
    @GetMapping("/auth/me")
    public ResponseEntity<SukiAccounts.Profile> me(
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.profile(sessions.userId(authorization)));
    }

    @Operation(summary = "生成四位情侣邀请码",
            description = "可提交自定义四位数字字符串（如 0042），省略 code 则随机生成。有效期 10 分钟，新码生成后替换旧码。",
            security = @SecurityRequirement(name = APP_TOKEN))
    @ApiResponse(responseCode = "200", description = "邀请码和有效时长", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "邀请码被占用或账号已绑定",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @PostMapping("/couple/invites")
    public ResponseEntity<SukiAccounts.Invite> createInvite(
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) InviteRequest request)
    {
        long userId = sessions.userId(authorization);
        String code = request == null ? null : request.code();
        if (code != null) validateCode(code);
        sessions.limit("invite-create", Long.toString(userId), 10, 600);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.issueInvite(userId, code));
    }

    @Operation(summary = "使用邀请码绑定情侣空间",
            description = "提交对方的四位邀请码。两位账号均未绑定时才可成功，成功后立即消耗邀请。",
            security = @SecurityRequirement(name = APP_TOKEN))
    @ApiResponse(responseCode = "200", description = "绑定成功，返回已更新的账号状态", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "邀请码无效或已过期",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "409", description = "使用了自己的邀请码或账号已绑定",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @ApiResponse(responseCode = "429", description = "尝试次数过多",
            content = @Content(schema = @Schema(implementation = ErrorBody.class)))
    @PostMapping("/couple/invites/accept")
    public ResponseEntity<SukiAccounts.Profile> acceptInvite(
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody InviteRequest request)
    {
        long userId = sessions.userId(authorization);
        validateCode(request.code());
        sessions.limit("invite-accept", Long.toString(userId), 5, 600);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.acceptInvite(userId, request.code()));
    }

    private static void validateCode(String code)
    {
        if (code == null || !code.matches("[0-9]{4}")) throw badRequest("邀请码必须为四位数字");
    }

    private static SukiApiException badRequest(String message)
    {
        return new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    private static String normalizedUsername(String value)
    {
        String username = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_.-]{3,32}")) throw badRequest("账号应为 3 到 32 位字母、数字、下划线、点或连字符");
        return username;
    }

    private static void validatePassword(String password)
    {
        if (password == null || password.isEmpty())
        {
            throw badRequest("请输入密码");
        }
    }

    public record Login(@Schema(example = "suki_a") String username,
            @Schema(format = "password", description = "密码需填写",
                    accessMode = Schema.AccessMode.WRITE_ONLY) String password) {}
    public record Registration(@Schema(example = "suki_a") String username,
            @Schema(format = "password", description = "密码需填写",
                    accessMode = Schema.AccessMode.WRITE_ONLY) String password) {}
    public record Refresh(String refreshToken, @Schema(description = "刷新重试复用的请求 UUID") UUID requestId) {}
    public record Logout(String refreshToken) {}
    public record InviteRequest(@Schema(pattern = "^[0-9]{4}$", example = "0042") String code) {}
    public record ErrorBody(String code, String message) {}
}
