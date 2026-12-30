package com.suki.server.module.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Suki App 用户账号。
 */
@Getter
@Setter
@TableName("suki_user")
public class SukiUser
{
    @TableId(value = "user_id", type = IdType.AUTO)
    private Long userId;
    private String username;
    private String role;
    private String passwordHash;
    private String nickname;
    private Integer status;
    private Long points;
    private LocalDateTime createdAt;
}
