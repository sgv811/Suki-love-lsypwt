package com.suki.server.module.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * 情侣绑定邀请码。
 */
@Getter
@Setter
@TableName("suki_couple_invite")
public class SukiCoupleInvite
{
    @TableId(value = "code_hash", type = IdType.INPUT)
    private byte[] codeHash;
    private Long issuerId;
    private LocalDateTime expiresAt;
}