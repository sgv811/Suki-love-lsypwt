package com.suki.server.module.sukilog.service;

import com.suki.server.module.sukilog.domain.Mood;
import com.suki.server.module.sukilog.dto.response.CalendarEntryResponse;
import com.suki.server.module.sukilog.dto.response.DayResponse;
import com.suki.server.module.sukilog.dto.response.EntryResponse;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * SukiLog 日记。
 */
public interface SukilogService
{
    EntryResponse save(long coupleId, long userId, LocalDate date, Mood mood, String note, String mediaId);

    DayResponse day(long coupleId, LocalDate date);

    List<CalendarEntryResponse> calendar(long coupleId, YearMonth month);
}