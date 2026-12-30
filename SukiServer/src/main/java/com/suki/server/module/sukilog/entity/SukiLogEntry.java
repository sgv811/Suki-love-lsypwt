package com.suki.server.module.sukilog.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * SukiLog 每日心情记录。表使用复合主键，仅通过 MyBatis-Plus 条件 Wrapper 读写，不使用按单主键的 ById 方法。
 */
@Getter
@Setter
@TableName("suki_log_entry")
public class SukiLogEntry
{
    private Long coupleId;
    private Long userId;
    private LocalDate logDate;
    private String mood;
    private String note;
    private String mediaId;
    private LocalDateTime updatedAt;
}