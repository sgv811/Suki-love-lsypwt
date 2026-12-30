package com.suki.server.module.album.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 相册摘要。
 */
@Schema(description = "相册摘要")
public record AlbumResponse(
        @Schema(description = "相册 UUID") String id,
        @Schema(description = "相册名称") String name,
        @Schema(description = "可见照片数量") long photoCount,
        @Schema(description = "封面照片 UUID，空相册为 null") String coverId)
{
}