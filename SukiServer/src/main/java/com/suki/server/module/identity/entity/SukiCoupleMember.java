package com.suki.server.module.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * 情侣空间成员。
 */
@Getter
@Setter
@TableName("suki_couple_member")
public class SukiCoupleMember
{
    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;
    private Long coupleId;
    private Integer memberSlot;
}