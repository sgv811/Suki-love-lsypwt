package com.suki.server.config;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class UploadConcurrencyConfig implements WebMvcConfigurer
{
    private final Semaphore slots = new Semaphore(2);

    @Override
    public void addInterceptors(InterceptorRegistry registry)
    {
        registry.addInterceptor(new HandlerInterceptor()
        {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            {
                if ("PUT".equals(request.getMethod()) && !slots.tryAcquire())
                {
                    throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ApiErrorCode.RATE_LIMITED, "上传繁忙，请稍后重试");
                }
                return true;
            }

            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                        Object handler, Exception error)
            {
                if ("PUT".equals(request.getMethod())) slots.release();
            }
        }).addPathPatterns("/api/v1/media/videos/*", "/api/v1/media/videos/*/thumbnail",
                           "/api/v1/albums/*/photos/*");
    }
}
