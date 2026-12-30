package com.suki.server.module.album.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 相册名称请求。
 */
@Schema(description = "相册名称请求")
public record AlbumNameRequest(
        @Schema(description = "相册名称，1 到 80 个字", example = "我们的旅行") String name)
{
}