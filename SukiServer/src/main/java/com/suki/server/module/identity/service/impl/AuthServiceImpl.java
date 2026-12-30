package com.suki.server.module.identity.service.impl;

import com.suki.server.module.identity.service.SessionPurpose;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.Validators;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.dto.response.TokensResponse;
import com.suki.server.module.identity.entity.SukiUser;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.mapper.SukiUserMapper;
import com.suki.server.framework.security.PasswordHasher;
import com.suki.server.framework.security.RateLimiter;
import com.suki.server.module.identity.service.SessionService;
import com.suki.server.module.identity.service.AuthService;
import com.suki.server.module.identity.service.ProfileService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 注册、登录、刷新与退出实现。
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService
{
    // 不存在的账号也执行一次同等消耗的校验，避免通过响应时间枚举账号。
    private static final String DUMMY_PASSWORD = "pbkdf2-sha256$" + "0".repeat(32) + "$" + "0".repeat(64);

    private final SukiUserMapper userMapper;
    private final SessionService sessions;
    private final ProfileService profiles;
    private final RateLimiter rateLimiter;

    @Override
    public void register(String username, String password, String ip)
    {
        String normalized = Validators.username(username);
        Validators.password(password);
        rateLimiter.check("register-ip", ip, 12, 600);

        SukiUser user = new SukiUser();
        user.setUsername(normalized);
        user.setPasswordHash(PasswordHasher.hash(password));
        user.setNickname(normalized);
        user.setStatus(1);
        user.setRole("ADMIN");
        try
        {
            userMapper.insert(user);
        }
        catch (DuplicateKeyException error)
        {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.USERNAME_TAKEN, ApiMessages.USERNAME_TAKEN);
        }
        // 注册接口不自动登录，客户端随后调用登录接口。
    }

    @Override
    public TokensResponse login(String username, String password, String ip, SessionPurpose purpose)
    {
        String normalized = Validators.username(username);
        Validators.password(password);
        rateLimiter.check("login-ip", ip, 30, 600);
        rateLimiter.check("login-account", normalized, 8, 600);

        SukiUser user = userMapper.selectOne(new LambdaQueryWrapper<SukiUser>()
                .eq(SukiUser::getUsername, normalized));
        boolean correct = PasswordHasher.matches(password, user == null ? DUMMY_PASSWORD : user.getPasswordHash());
        if (!correct || user == null || user.getStatus() == null || user.getStatus() != 1)
        {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.LOGIN_INVALID, ApiMessages.LOGIN_FAILED);
        }
        if (purpose == SessionPurpose.ADMIN && !"ADMIN".equals(user.getRole()))
        {
            throw new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.ADMIN_REQUIRED, "需要管理员账号");
        }
        if (purpose == SessionPurpose.APP)
        {
            ProfileResponse profile = profiles.profile(user.getUserId());
            return sessions.create(user.getUserId(), purpose).withProfile(profile);
        }
        return sessions.create(user.getUserId(), purpose);
    }

    @Override
    public TokensResponse refresh(String refreshToken, UUID requestId, SessionPurpose purpose)
    {
        if (requestId == null)
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.REFRESH_REQUEST_ID_REQUIRED);
        }
        return sessions.rotate(refreshToken, requestId, purpose);
    }

    @Override
    public void logout(String authorization, String refreshToken, SessionPurpose purpose)
    {
        sessions.logout(authorization, refreshToken, purpose);
    }

    @Override
    public ProfileResponse me(String authorization)
    {
        return profiles.profile(sessions.userId(authorization));
    }
}
