package com.suki.server.module.identity.facade.impl;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.facade.AuthContext;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.identity.service.ProfileService;
import com.suki.server.module.identity.service.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 认证门面实现。
 */
@Component
@RequiredArgsConstructor
public class AuthFacadeImpl implements AuthFacade
{
    private final SessionService sessions;
    private final ProfileService profiles;

    @Override
    public long userId(String authorization)
    {
        return sessions.userId(authorization);
    }

    @Override
    public AuthContext requireUser(String authorization)
    {
        long userId = sessions.userId(authorization);
        ProfileResponse profile = profiles.profile(userId);
        return new AuthContext(userId, profile.coupleId());
    }

    @Override
    public CoupleContext requireCouple(String authorization)
    {
        AuthContext context = requireUser(authorization);
        if (context.coupleId() == null)
        {
            throw new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.COUPLE_REQUIRED, ApiMessages.COUPLE_REQUIRED);
        }
        return new CoupleContext(context.userId(), context.coupleId());
    }
}