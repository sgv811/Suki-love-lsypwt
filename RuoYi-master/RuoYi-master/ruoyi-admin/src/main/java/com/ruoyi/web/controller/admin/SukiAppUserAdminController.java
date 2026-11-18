package com.ruoyi.web.controller.admin;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.constant.ShiroConstants;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.web.controller.suki.SukiAccounts;
import com.ruoyi.web.controller.suki.SukiSessions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import org.apache.shiro.SecurityUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/app-users")
@Tag(name = "Suki App 用户管理")
public class SukiAppUserAdminController
{
    private final SukiAccounts accounts;
    private final SukiSessions sessions;
    public SukiAppUserAdminController(SukiAccounts accounts, SukiSessions sessions)
    {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @GetMapping
    @Operation(summary = "分页查询 App 用户", description = "按用户名或昵称筛选 Suki App 用户，不返回密码哈希。")
    public Page<AppUser> list(@RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String q)
    {
        requireAdmin();
        validatePage(page, size);
        long total = accounts.adminUserCount(q);
        List<AppUser> rows = accounts.adminUsers(q, (page - 1) * size, size).stream()
                .map(AppUser::from).toList();
        return new Page<>(rows, total, page, size);
    }

    @PostMapping
    @Log(title = "Suki App 用户管理", businessType = BusinessType.INSERT, isSaveRequestData = false)
    @Operation(summary = "创建 App 用户", description = "后台创建账号，密码只用于 PBKDF2 哈希，不回显；请求需携带 X-CSRF-Token。")
    public AppUser create(@RequestBody CreateUser request, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        requireAdmin();
        requireCsrf(token);
        return AppUser.from(accounts.createAdminUser(request.username(), request.nickname(), request.password()));
    }

    @PutMapping("/{userId}")
    @Log(title = "Suki App 用户管理", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "修改 App 用户", description = "更新登录账号、显示昵称和启用状态；请求需携带 X-CSRF-Token。")
    public AppUser update(@PathVariable long userId, @RequestBody UpdateUser request,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        requireAdmin();
        requireCsrf(token);
        AppUser user = AppUser.from(accounts.updateAdminUser(userId, request.username(), request.nickname(), request.status()));
        if (request.status() == 0) sessions.revokeUser(userId);
        return user;
    }

    @PostMapping("/{userId}/password-reset")
    @Log(title = "Suki App 用户密码重置", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "重置 App 用户密码", description = "设置新密码并撤销该用户所有已有 App 会话；请求需携带 X-CSRF-Token。")
    public Map<String, Boolean> resetPassword(@PathVariable long userId, @RequestBody ResetPassword request,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        requireAdmin();
        requireCsrf(token);
        accounts.resetAdminPassword(userId, request.password());
        sessions.revokeUser(userId);
        return Map.of("reset", true);
    }

    @DeleteMapping("/{userId}")
    @Log(title = "Suki App 用户停用", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "停用 App 用户", description = "将账号标记为停用并撤销现存 App 会话，保留关联日记和媒体；请求需携带 X-CSRF-Token。")
    public Map<String, Boolean> deactivate(@PathVariable long userId,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        requireAdmin();
        requireCsrf(token);
        accounts.deactivateAdminUser(userId);
        sessions.revokeUser(userId);
        return Map.of("deactivated", true);
    }

    private static void validatePage(int page, int size)
    {
        if (page < 1 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
    }

    private static void requireCsrf(String token)
    {
        Object expected = SecurityUtils.getSubject().getSession().getAttribute(ShiroConstants.CSRF_TOKEN);
        if (expected == null || token == null || !MessageDigest.isEqual(
                expected.toString().getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请刷新管理会话");
    }

    private static void requireAdmin()
    {
        if (!SecurityUtils.getSubject().isAuthenticated() || !ShiroUtils.isAdmin())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要超级管理员会话");
    }

    public record CreateUser(String username, String nickname, String password) {}
    public record UpdateUser(String username, String nickname, int status) {}
    public record ResetPassword(String password) {}
    public record Page<T>(List<T> rows, long total, int page, int size) {}
    public record AppUser(long userId, String username, String nickname, int status,
            java.time.Instant createdAt, Long coupleId)
    {
        static AppUser from(SukiAccounts.AdminAccount user)
        {
            return new AppUser(user.userId(), user.username(), user.nickname(), user.status(), user.createdAt(), user.coupleId());
        }
    }
}
