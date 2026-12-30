package com.suki.server.config.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 限流配置。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "suki.rate-limit")
public class RateLimitProperties
{
    /** 是否信任 X-Forwarded-For 头来获取客户端 IP。 */
    private boolean trustForwardedFor = false;
}