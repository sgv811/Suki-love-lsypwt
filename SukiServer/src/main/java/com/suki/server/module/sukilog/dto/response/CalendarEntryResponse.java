package com.suki.server.module.sukilog.dto.response;

import com.suki.server.module.sukilog.domain.Mood;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

/**
 * 月历上的心情标记。
 */
@Schema(description = "月历上的心情标记")
public record CalendarEntryResponse(
        @Schema(description = "日期") LocalDate date,
        @Schema(description = "作者用户 ID") long userId,
        @Schema(description = "心情") Mood mood)
{
}