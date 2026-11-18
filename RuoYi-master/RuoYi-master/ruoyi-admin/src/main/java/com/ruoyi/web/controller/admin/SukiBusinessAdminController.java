package com.ruoyi.web.controller.admin;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.constant.ShiroConstants;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.web.controller.suki.SukiAccounts;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.apache.shiro.SecurityUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/suki")
@Tag(name = "Suki 业务表管理")
public class SukiBusinessAdminController
{
    private final JdbcTemplate jdbc;
    private final SukiAccounts accounts;

    public SukiBusinessAdminController(JdbcTemplate jdbc, SukiAccounts accounts)
    {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    @PostMapping("/couples")
    @Log(title = "创建情侣空间", businessType = BusinessType.INSERT, isSaveRequestData = false)
    @Operation(summary = "创建情侣空间", description = "创建日记时区设置；空间成员通过成员管理单独绑定。")
    public Map<String, Long> createCouple(@RequestBody CoupleRequest request, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        String zone = timezone(request.timeZone());
        jdbc.update("INSERT INTO suki_couple (time_zone) VALUES (?)", zone);
        return Map.of("coupleId", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
    }

    @PutMapping("/couples/{id}")
    @Log(title = "修改情侣空间", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "修改情侣空间", description = "更新情侣空间所使用的日记归档时区。")
    public Map<String, Boolean> updateCouple(@PathVariable long id, @RequestBody CoupleRequest request,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        if (jdbc.update("UPDATE suki_couple SET time_zone=? WHERE couple_id=?", timezone(request.timeZone()), id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "情侣空间不存在");
        return Map.of("updated", true);
    }

    @DeleteMapping("/couples/{id}")
    @Log(title = "删除情侣空间", businessType = BusinessType.DELETE)
    @Operation(summary = "删除空情侣空间", description = "仅当空间没有成员、日记或媒体记录时删除；有关联数据时返回 409。")
    public Map<String, Boolean> deleteCouple(@PathVariable long id, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        try {
            if (jdbc.update("DELETE FROM suki_couple WHERE couple_id=?", id) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "情侣空间不存在");
            return Map.of("deleted", true);
        } catch (DataIntegrityViolationException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT, "空间仍有关联成员、日记或视频"); }
    }

    @PostMapping("/members")
    @Log(title = "添加情侣空间成员", businessType = BusinessType.INSERT)
    @Operation(summary = "添加情侣空间成员", description = "将 App 用户关联到空间和成员位；每个空间最多两个成员，成员位为 1 或 2。")
    public Map<String, Boolean> createMember(@RequestBody MemberRequest request, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token); validateMember(request);
        try { jdbc.update("INSERT INTO suki_couple_member (couple_id,user_id,member_slot) VALUES (?,?,?)", request.coupleId(), request.userId(), request.memberSlot()); }
        catch (DataIntegrityViolationException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT, "用户已加入空间，或空间成员位已被占用"); }
        return Map.of("created", true);
    }

    @PutMapping("/members/{userId}")
    @Log(title = "调整情侣空间成员", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改情侣空间成员位", description = "仅更改成员位，不转移成员所属空间。")
    public Map<String, Boolean> updateMember(@PathVariable long userId, @RequestBody MemberRequest request,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        if (request.memberSlot() != 1 && request.memberSlot() != 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "成员位只能为 1 或 2");
        try {
            if (jdbc.update("UPDATE suki_couple_member SET member_slot=? WHERE user_id=? AND couple_id=?", request.memberSlot(), userId, request.coupleId()) == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "空间成员不存在");
        } catch (DataIntegrityViolationException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT, "该空间成员位已被占用"); }
        return Map.of("updated", true);
    }

    @DeleteMapping("/members/{userId}/{coupleId}")
    @Log(title = "移除情侣空间成员", businessType = BusinessType.DELETE)
    @Operation(summary = "移除情侣空间成员", description = "解除用户与情侣空间的关联；日记和视频记录保留。")
    public Map<String, Boolean> deleteMember(@PathVariable long userId, @PathVariable long coupleId,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        if (jdbc.update("DELETE FROM suki_couple_member WHERE user_id=? AND couple_id=?", userId, coupleId) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "空间成员不存在");
        return Map.of("deleted", true);
    }

    @PostMapping("/invites")
    @Log(title = "后台生成绑定邀请码", businessType = BusinessType.INSERT, isSaveRequestData = false)
    @Operation(summary = "为 App 用户生成绑定邀请码", description = "生成十分钟有效的四位邀请码，仅本次响应返回明文邀请码，数据库仅保存摘要。")
    public SukiAccounts.Invite createInvite(@RequestBody InviteRequest request, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        return accounts.issueInvite(request.userId(), null);
    }

    @DeleteMapping("/invites/{issuerId}")
    @Log(title = "撤销绑定邀请码", businessType = BusinessType.DELETE)
    @Operation(summary = "撤销 App 用户的绑定邀请码", description = "删除该用户当前未过期的邀请码。")
    public Map<String, Boolean> deleteInvite(@PathVariable long issuerId, @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        jdbc.update("DELETE FROM suki_couple_invite WHERE issuer_id=?", issuerId);
        return Map.of("deleted", true);
    }

    @PutMapping("/media/{id}/archive")
    @Log(title = "归档 Suki 视频", businessType = BusinessType.UPDATE)
    @Operation(summary = "归档或恢复视频记录", description = "更新媒体状态；文件对象和已关联日记会保留。status 为 0 归档、1 可用。")
    public Map<String, Boolean> archiveMedia(@PathVariable String id, @RequestBody MediaStatus request,
            @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        admin(token);
        if (request.status() != 0 && request.status() != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "视频状态只能为 0 或 1");
        if (jdbc.update("UPDATE suki_media SET status=? WHERE media_id=?", request.status(), id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "视频记录不存在");
        return Map.of("updated", true);
    }

    private void validateMember(MemberRequest request)
    {
        if (request.coupleId() <= 0 || request.userId() <= 0 || (request.memberSlot() != 1 && request.memberSlot() != 2))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "成员、空间或成员位无效");
    }

    private static String timezone(String value)
    {
        try { return java.time.ZoneId.of(value).getId(); }
        catch (RuntimeException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "时区无效"); }
    }

    private static void admin(String token)
    {
        if (!SecurityUtils.getSubject().isAuthenticated() || !ShiroUtils.isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要超级管理员会话");
        Object expected = SecurityUtils.getSubject().getSession().getAttribute(ShiroConstants.CSRF_TOKEN);
        if (expected == null || token == null || !MessageDigest.isEqual(expected.toString().getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请刷新管理会话");
    }

    public record CoupleRequest(String timeZone) {}
    public record MemberRequest(long coupleId, long userId, int memberSlot) {}
    public record InviteRequest(long userId) {}
    public record MediaStatus(int status) {}
}
