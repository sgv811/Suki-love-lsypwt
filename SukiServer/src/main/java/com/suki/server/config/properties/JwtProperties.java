package com.suki.server.config.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT 与刷新令牌配置。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "suki.auth")
public class JwtProperties
{
    /** HMAC-SHA256 签名密钥，至少 32 字节，生产环境必须通过环境变量提供。 */
    private String jwtSecret;
    /** JWT 签发者。 */
    private String issuer = "suki-app";
    /** 访问令牌有效期（秒）。 */
    private long accessSeconds = 3600;
    /** 刷新令牌有效期（秒）。 */
    private long refreshSeconds = 2592000;
    /** 管理后台滚动会话有效期（秒）。 */
    private long adminRefreshSeconds = 5184000;
    /** HTTPS 由反向代理终止时也要求管理员 Cookie 使用 HTTPS。 */
    private boolean adminCookieSecure;
    /** 刷新重放窗口（秒）。 */
    private long refreshReplaySeconds = 60;
}
