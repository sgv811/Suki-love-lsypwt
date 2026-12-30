package com.suki.server.module.sukilog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * SukiLog 私有视频。
 */
@Getter
@Setter
@TableName("suki_media")
public class SukiMedia
{
    @TableId(value = "media_id", type = IdType.INPUT)
    private String mediaId;
    private Long coupleId;
    private Long ownerId;
    private String objectKey;
    private String thumbnailKey;
    private byte[] contentHash;
    private Long sizeBytes;
    private Integer durationMs;
    private Integer status;
    private LocalDateTime createdAt;
}