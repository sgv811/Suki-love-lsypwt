package com.suki.server.module.sukilog.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/**
 * 某一天双方的 SukiLog。
 */
@Schema(description = "某一天双方的 SukiLog")
public record DayResponse(
        @Schema(description = "日期") LocalDate date,
        @Schema(description = "双方记录是否都已发布") boolean exportReady,
        @Schema(description = "当天已发布的记录") List<EntryResponse> entries)
{
}