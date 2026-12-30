package com.suki.server.module.identity.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.suki.server.common.exception.ApiException;
import com.suki.server.config.properties.AppUpdateProperties;
import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.module.identity.service.SessionService;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

class AdminUpdatePermissionTest
{
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @SuppressWarnings("deprecation")
    void publishingRespectsAdminPolicyAndLeavesDownloadsPublic(boolean allowAllAdmins) throws Exception
    {
        var sessions = mock(SessionService.class);
        when(sessions.userId("Bearer publisher", SessionPurpose.ADMIN)).thenReturn(17L);
        when(sessions.userId("Bearer another-admin", SessionPurpose.ADMIN)).thenReturn(23L);
        var registry = new TestRegistry();
        new AdminWebConfig(sessions, new AppUpdateProperties(17L, allowAllAdmins))
                .addInterceptors(registry);
        String publish = "/api/admin/app-updates/abc/publish";
        var registered = registry.mapped();
        var handlers = registered.stream().filter(it -> it.matches(publish, new AntPathMatcher())).toList();
        assertEquals(2, handlers.size());
        assertTrue(registered.stream().noneMatch(it -> it.matches("/api/v1/app-updates/latest", new AntPathMatcher())));
        assertTrue(registered.stream().noneMatch(it -> it.matches("/api/v1/app-updates/abc/apk", new AntPathMatcher())));

        var denied = new MockHttpServletRequest();
        denied.addHeader(HttpHeaders.AUTHORIZATION, "Bearer another-admin");
        var allowed = new MockHttpServletRequest();
        allowed.addHeader(HttpHeaders.AUTHORIZATION, "Bearer publisher");
        var response = new MockHttpServletResponse();
        assertTrue(handlers.get(0).preHandle(denied, response, this));
        if (allowAllAdmins)
        {
            assertTrue(handlers.get(1).preHandle(denied, response, this));
        }
        else
        {
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ApiException.class,
                    () -> handlers.get(1).preHandle(denied, response, this)).status());
        }
        for (var handler : handlers) assertTrue(handler.preHandle(allowed, response, this));
    }

    private static class TestRegistry extends InterceptorRegistry
    {
        List<MappedInterceptor> mapped()
        {
            return getInterceptors().stream().map(MappedInterceptor.class::cast).toList();
        }
    }
}
