package com.suki.server.module.sukilog.dto.response;

import com.suki.server.module.sukilog.domain.Mood;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 一条 SukiLog 记录。
 */
@Schema(description = "一条 SukiLog 记录")
public record EntryResponse(
        @Schema(description = "记录作者的用户 ID") long userId,
        @Schema(description = "记录日期") LocalDate date,
        @Schema(description = "心情") Mood mood,
        @Schema(description = "心情文字") String note,
        @Schema(description = "关联视频 UUID") String mediaId,
        @Schema(description = "视频时长（毫秒）") Integer durationMs,
        @Schema(description = "最后更新时间（ISO-8601 UTC）") Instant updatedAt)
{
}