package com.suki.server.module.identity;

import com.suki.server.common.exception.ApiException;
import com.suki.server.framework.security.JwtService;
import com.suki.server.module.identity.entity.SukiAuthSession;
import com.suki.server.module.identity.entity.SukiUser;
import com.suki.server.module.identity.mapper.SukiAuthSessionMapper;
import com.suki.server.module.identity.mapper.SukiUserMapper;
import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.module.identity.service.impl.SessionServiceImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionPurposeTest
{
    private final SukiAuthSessionMapper sessions = mock(SukiAuthSessionMapper.class);
    private final SukiUserMapper users = mock(SukiUserMapper.class);
    private final JwtService jwt = mock(JwtService.class);
    private final SessionServiceImpl service = new SessionServiceImpl(sessions, users, jwt, null, null);

    private void session(String purpose)
    {
        var session = new SukiAuthSession();
        session.setPurpose(purpose);
        session.setRevoked(0);
        session.setUserId(12L);
        session.setRefreshExpiresAt(Long.MAX_VALUE);
        when(sessions.selectById("session")).thenReturn(session);
        when(jwt.parse("token")).thenReturn(new JwtService.AccessClaims(12L, "session", Long.MAX_VALUE));
    }

    @Test
    void appSessionCannotEnterAdminArea()
    {
        session("APP");
        assertThrows(ApiException.class, () -> service.userId("Bearer token", SessionPurpose.ADMIN));
        verifyNoInteractions(users);
    }

    @Test
    void adminSessionChecksCurrentRoleAndAccountStatus()
    {
        session("ADMIN");
        var user = new SukiUser();
        user.setStatus(1);
        user.setRole("ADMIN");
        when(users.selectById(12L)).thenReturn(user);
        assertEquals(12L, service.userId("Bearer token", SessionPurpose.ADMIN));
        assertThrows(ApiException.class, () -> service.userId("Bearer token"));
        user.setRole("USER");
        assertThrows(ApiException.class, () -> service.userId("Bearer token", SessionPurpose.ADMIN));
        user.setRole("ADMIN");
        user.setStatus(0);
        assertThrows(ApiException.class, () -> service.userId("Bearer token", SessionPurpose.ADMIN));
    }
}
