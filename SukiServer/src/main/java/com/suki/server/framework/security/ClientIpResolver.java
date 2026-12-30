package com.suki.server.framework.security;

import com.suki.server.config.properties.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 解析客户端 IP，可选择信任反向代理写入的 X-Forwarded-For。
 */
@Component
@RequiredArgsConstructor
public class ClientIpResolver
{
    private final RateLimitProperties properties;

    public String resolve(HttpServletRequest request)
    {
        if (properties.isTrustForwardedFor())
        {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank())
            {
                return forwarded.split(",", 2)[0].strip();
            }
        }
        return request.getRemoteAddr();
    }
}