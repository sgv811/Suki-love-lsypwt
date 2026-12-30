package com.suki.server.module.identity.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.Hashing;
import com.suki.server.common.util.Validators;
import com.suki.server.module.identity.dto.response.InviteResponse;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.entity.SukiCouple;
import com.suki.server.module.identity.entity.SukiCoupleInvite;
import com.suki.server.module.identity.entity.SukiCoupleMember;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.mapper.SukiCoupleInviteMapper;
import com.suki.server.module.identity.mapper.SukiCoupleMapper;
import com.suki.server.module.identity.mapper.SukiCoupleMemberMapper;
import com.suki.server.framework.security.RateLimiter;
import com.suki.server.module.identity.service.CoupleService;
import com.suki.server.module.identity.service.ProfileService;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 情侣邀请码与绑定实现。
 */
@Service
@RequiredArgsConstructor
public class CoupleServiceImpl implements CoupleService
{
    private static final int INVITE_SECONDS = 600;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SukiCoupleMapper coupleMapper;
    private final SukiCoupleMemberMapper memberMapper;
    private final SukiCoupleInviteMapper inviteMapper;
    private final ProfileService profiles;
    private final RateLimiter rateLimiter;

    @Override
    @Transactional
    public InviteResponse createInvite(long userId, String code)
    {
        if (code != null)
        {
            Validators.inviteCode(code);
        }
        rateLimiter.check("invite-create", Long.toString(userId), 10, 600);

        profiles.lockActiveUser(userId);
        requireUnbound(userId);
        inviteMapper.delete(new LambdaQueryWrapper<SukiCoupleInvite>()
                .eq(SukiCoupleInvite::getIssuerId, userId));

        for (int attempt = 0; attempt < (code == null ? 5 : 1); attempt++)
        {
            String candidate = code == null
                    ? String.format(Locale.ROOT, "%04d", RANDOM.nextInt(10_000)) : code;
            byte[] codeHash = inviteHash(candidate);
            inviteMapper.delete(new LambdaQueryWrapper<SukiCoupleInvite>()
                    .eq(SukiCoupleInvite::getCodeHash, codeHash)
                    .le(SukiCoupleInvite::getExpiresAt, nowUtc()));
            try
            {
                SukiCoupleInvite invite = new SukiCoupleInvite();
                invite.setCodeHash(codeHash);
                invite.setIssuerId(userId);
                invite.setExpiresAt(nowUtc().plusSeconds(INVITE_SECONDS));
                inviteMapper.insert(invite);
                return new InviteResponse(candidate, INVITE_SECONDS);
            }
            catch (DuplicateKeyException error)
            {
                if (code != null)
                {
                    throw conflict(ApiErrorCode.INVITE_IN_USE, ApiMessages.INVITE_IN_USE);
                }
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.INVITE_UNAVAILABLE,
                ApiMessages.INVITE_UNAVAILABLE);
    }

    @Override
    @Transactional
    public ProfileResponse acceptInvite(long userId, String code)
    {
        Validators.inviteCode(code);
        rateLimiter.check("invite-accept", Long.toString(userId), 5, 600);

        SukiCoupleInvite invite = inviteMapper.selectOne(new LambdaQueryWrapper<SukiCoupleInvite>()
                .select(SukiCoupleInvite::getIssuerId)
                .eq(SukiCoupleInvite::getCodeHash, inviteHash(code))
                .gt(SukiCoupleInvite::getExpiresAt, nowUtc()));
        if (invite == null)
        {
            throw inviteInvalid();
        }
        Long issuerId = invite.getIssuerId();
        if (issuerId == userId)
        {
            throw conflict(ApiErrorCode.INVITE_OWN_CODE, ApiMessages.INVITE_OWN_CODE);
        }

        // 按用户 ID 顺序锁定，避免双方同时接受邀请时死锁。
        profiles.lockActiveUser(Math.min(userId, issuerId));
        profiles.lockActiveUser(Math.max(userId, issuerId));

        SukiCoupleInvite lockedInvite = inviteMapper.selectOne(new LambdaQueryWrapper<SukiCoupleInvite>()
                .select(SukiCoupleInvite::getIssuerId)
                .eq(SukiCoupleInvite::getCodeHash, inviteHash(code))
                .gt(SukiCoupleInvite::getExpiresAt, nowUtc())
                .last("FOR UPDATE"));
        if (lockedInvite == null || !lockedInvite.getIssuerId().equals(issuerId))
        {
            throw inviteInvalid();
        }
        requireUnbound(userId);
        requireUnbound(issuerId);

        SukiCouple couple = new SukiCouple();
        couple.setTimeZone("Asia/Shanghai");
        coupleMapper.insert(couple);

        insertMember(issuerId, couple.getCoupleId(), 1);
        insertMember(userId, couple.getCoupleId(), 2);
        inviteMapper.delete(new LambdaQueryWrapper<SukiCoupleInvite>()
                .in(SukiCoupleInvite::getIssuerId, List.of(issuerId, userId)));
        return profiles.profile(userId);
    }

    private void requireUnbound(long userId)
    {
        SukiCoupleMember existing = memberMapper.selectOne(new LambdaQueryWrapper<SukiCoupleMember>()
                .select(SukiCoupleMember::getUserId)
                .eq(SukiCoupleMember::getUserId, userId)
                .last("FOR UPDATE"));
        if (existing != null)
        {
            throw conflict(ApiErrorCode.COUPLE_ALREADY_BOUND, ApiMessages.COUPLE_ALREADY_BOUND);
        }
    }

    private void insertMember(long userId, long coupleId, int slot)
    {
        SukiCoupleMember member = new SukiCoupleMember();
        member.setUserId(userId);
        member.setCoupleId(coupleId);
        member.setMemberSlot(slot);
        memberMapper.insert(member);
    }

    private static byte[] inviteHash(String code)
    {
        return Hashing.sha256(code.getBytes(StandardCharsets.US_ASCII));
    }

    private static LocalDateTime nowUtc()
    {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static ApiException inviteInvalid()
    {
        return new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.INVITE_INVALID, ApiMessages.INVITE_INVALID);
    }

    private static ApiException conflict(String code, String message)
    {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}