package com.suki.server.module.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * 情侣空间。
 */
@Getter
@Setter
@TableName("suki_couple")
public class SukiCouple
{
    @TableId(value = "couple_id", type = IdType.AUTO)
    private Long coupleId;
    private String timeZone;
    private LocalDateTime createdAt;
}