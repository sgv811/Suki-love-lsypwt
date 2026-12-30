package com.suki.server.module.album.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 共享相册列表与容量。
 */
@Schema(description = "共享相册列表与容量")
public record AlbumListResponse(
        @Schema(description = "相册列表") List<AlbumResponse> albums,
        @Schema(description = "已使用照片数量") long used,
        @Schema(description = "照片容量上限") int capacity)
{
}