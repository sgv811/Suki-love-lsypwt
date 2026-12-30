package com.suki.server.module.album.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * 相册照片。
 */
@Getter
@Setter
@TableName("suki_album_photo")
public class SukiAlbumPhoto
{
    @TableId(value = "photo_id", type = IdType.INPUT)
    private String photoId;
    private String albumId;
    private Long uploaderId;
    private LocalDate captureDate;
    private LocalDateTime uploadedAt;
    private Integer sizeBytes;
    private String contentSha256;
    private String objectKey;
    private String thumbnailKey;
    private LocalDateTime thumbnailRetryAt;
    private LocalDateTime uploadRetryAt;
    private Integer state;
    private LocalDateTime updatedAt;
}