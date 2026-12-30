package com.suki.server.module.album.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * 恋爱相册。
 */
@Getter
@Setter
@TableName("suki_album")
public class SukiAlbum
{
    @TableId(value = "album_id", type = IdType.INPUT)
    private String albumId;
    private Long coupleId;
    private String name;
    private LocalDateTime createdAt;
}