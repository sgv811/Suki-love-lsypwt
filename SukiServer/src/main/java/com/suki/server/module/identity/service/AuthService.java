package com.suki.server.module.identity.service;

import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.dto.response.TokensResponse;
import java.util.UUID;

/**
 * App 注册、登录、令牌刷新与退出。
 */
public interface AuthService
{
    void register(String username, String password, String ip);

    TokensResponse login(String username, String password, String ip, SessionPurpose purpose);

    TokensResponse refresh(String refreshToken, UUID requestId, SessionPurpose purpose);

    void logout(String authorization, String refreshToken, SessionPurpose purpose);

    ProfileResponse me(String authorization);
}