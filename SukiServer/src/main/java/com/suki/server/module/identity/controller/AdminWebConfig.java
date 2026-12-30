package com.suki.server.module.identity.controller;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.config.properties.AppUpdateProperties;
import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.module.identity.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class AdminWebConfig implements WebMvcConfigurer
{
    public static final String ADMIN_USER_ID = "suki.admin.userId";
    private final SessionService sessions;
    private final AppUpdateProperties appUpdates;

    @Override
    public void addInterceptors(InterceptorRegistry registry)
    {
        registry.addInterceptor(new HandlerInterceptor()
        {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            {
                long userId = sessions.userId(request.getHeader(HttpHeaders.AUTHORIZATION), SessionPurpose.ADMIN);
                request.setAttribute(ADMIN_USER_ID, userId);
                return true;
            }
        }).addPathPatterns("/api/admin/**")
          .excludePathPatterns("/api/admin/auth/login", "/api/admin/auth/refresh", "/api/admin/auth/logout",
                  "/api/admin/auth/browser/login", "/api/admin/auth/browser/refresh", "/api/admin/auth/browser/logout");
        registry.addInterceptor(new HandlerInterceptor()
        {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            {
                if (!(request.getAttribute(ADMIN_USER_ID) instanceof Long userId) || !appUpdates.allowsAdminPublisher(userId))
                {
                    throw new ApiException(HttpStatus.FORBIDDEN, ApiErrorCode.ADMIN_REQUIRED, "当前账号没有应用发布权限");
                }
                return true;
            }
        }).addPathPatterns("/api/admin/app-updates", "/api/admin/app-updates/**").order(1);
    }
}
