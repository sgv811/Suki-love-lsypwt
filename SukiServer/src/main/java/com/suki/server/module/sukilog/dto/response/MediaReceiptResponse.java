package com.suki.server.module.sukilog.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 视频上传回执。
 */
@Schema(description = "视频上传回执")
public record MediaReceiptResponse(
        @Schema(description = "视频 UUID") String id,
        @Schema(description = "文件字节数") long size,
        @Schema(description = "录像时长（毫秒），客户端未提供时为 null") Integer durationMs,
        @Schema(description = "媒体类型，固定为 video/mp4") String contentType)
{
}