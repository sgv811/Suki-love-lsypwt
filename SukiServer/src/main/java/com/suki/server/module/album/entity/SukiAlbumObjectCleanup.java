package com.suki.server.module.album.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * 待清理的 OSS 对象队列。
 */
@Getter
@Setter
@TableName("suki_album_object_cleanup")
public class SukiAlbumObjectCleanup
{
    @TableId(value = "object_key", type = IdType.INPUT)
    private String objectKey;
    private LocalDateTime cleanupAt;
}