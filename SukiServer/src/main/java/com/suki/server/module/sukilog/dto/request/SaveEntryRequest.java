package com.suki.server.module.sukilog.dto.request;

import com.suki.server.module.sukilog.domain.Mood;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 保存当天 SukiLog 的请求。
 */
@Schema(description = "保存当天 SukiLog 的请求")
public record SaveEntryRequest(
        @Schema(description = "心情", example = "Happy") Mood mood,
        @Schema(description = "心情文字，最多 500 字", example = "今天一起出去走走") String note,
        @Schema(description = "自己已上传完成的视频 UUID") String mediaId)
{
}