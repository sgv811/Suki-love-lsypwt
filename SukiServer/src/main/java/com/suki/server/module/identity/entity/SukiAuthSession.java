package com.suki.server.module.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * JWT 认证会话与刷新令牌轮换状态。
 */
@Getter
@Setter
@TableName("suki_auth_session")
public class SukiAuthSession
{
    @TableId(value = "session_id", type = IdType.INPUT)
    private String sessionId;
    private Long userId;
    private String purpose;
    private String refreshHash;
    private String previousRefreshHash;
    private String rotationRequestId;
    private String rotationKey;
    private Long rotationUntil;
    private Long accessExpiresAt;
    private Long refreshExpiresAt;
    private Integer revoked;
    private LocalDateTime createdAt;
    private LocalDateTime lastUsedAt;
}