package com.suki.server.config.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 阿里云 OSS 与媒体大小限制配置。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "suki.media")
public class MediaProperties
{
    private String bucket = "";
    private String region = "";
    private String endpoint = "";
    private String publicEndpoint = "";
    private String playbackEndpoint = "";
    private String apkDownloadEndpoint = "";
    private String accessKeyId = "";
    private String accessKeySecret = "";
    /** 旧版 /api/media 调试接口使用的令牌，新接口不使用，保留配置兼容。 */
    private String token = "";
    private long videoMaxBytes = 24L * 1024 * 1024;
    private long videoThumbnailMaxBytes = 128L * 1024;
    private long photoMaxBytes = 10L * 1024 * 1024;
    private int albumCapacity = 1000;
}
