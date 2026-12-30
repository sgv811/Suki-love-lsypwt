package com.suki.server.module.sukilog.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.TimeSupport;
import com.suki.server.common.util.Validators;
import com.suki.server.module.sukilog.domain.Mood;
import com.suki.server.module.sukilog.dto.response.CalendarEntryResponse;
import com.suki.server.module.sukilog.dto.response.DayResponse;
import com.suki.server.module.sukilog.dto.response.EntryResponse;
import com.suki.server.module.sukilog.entity.SukiLogEntry;
import com.suki.server.module.sukilog.entity.SukiMedia;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.sukilog.mapper.CheckInStatsStore;
import com.suki.server.module.sukilog.mapper.SukiLogEntryMapper;
import com.suki.server.module.sukilog.mapper.SukiMediaMapper;
import com.suki.server.module.sukilog.service.SukilogService;
import com.suki.server.module.points.service.impl.PointsService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SukiLog 日记实现，复合主键通过 MyBatis-Plus Wrapper 读写。
 */
@Service
@RequiredArgsConstructor
public class SukilogServiceImpl implements SukilogService
{
    private final SukiLogEntryMapper logMapper;
    private final SukiMediaMapper mediaMapper;
    private final CheckInStatsStore checkInStats;
    private final PointsService points;

    @Override
    @Transactional
    public EntryResponse save(long coupleId, long userId, LocalDate date, Mood mood, String note, String mediaId)
    {
        Validators.videoId(mediaId);
        String text = note == null ? "" : note;
        if (mood == null || text.codePointCount(0, text.length()) > 500)
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.SUKILOG_INVALID);
        }
        checkInStats.lockCouple(coupleId);
        SukiMedia media = mediaMapper.selectOne(new LambdaQueryWrapper<SukiMedia>()
                .eq(SukiMedia::getMediaId, mediaId)
                .eq(SukiMedia::getCoupleId, coupleId)
                .eq(SukiMedia::getOwnerId, userId));
        if (media == null)
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_NOT_FOUND, ApiMessages.MEDIA_NOT_FOUND);
        }
        if (media.getStatus() == null || media.getStatus() != 1)
        {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.UPLOAD_NOT_READY, ApiMessages.UPLOAD_NOT_READY);
        }

        LambdaUpdateWrapper<SukiLogEntry> update = entryUpdate(coupleId, userId, date, mood, text, mediaId);
        int updated = logMapper.update(null, update);
        if (updated == 0)
        {
            SukiLogEntry entry = new SukiLogEntry();
            entry.setCoupleId(coupleId);
            entry.setUserId(userId);
            entry.setLogDate(date);
            entry.setMood(mood.name());
            entry.setNote(text);
            entry.setMediaId(mediaId);
            entry.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
            int inserted = 0;
            try
            {
                inserted = logMapper.insert(entry);
            }
            catch (DuplicateKeyException error)
            {
                // 记录已存在时，保留原条数并重试更新。
                logMapper.update(null, entryUpdate(coupleId, userId, date, mood, text, mediaId));
            }
            if (inserted == 1)
            {
                checkInStats.recordAdded(coupleId, userId, date);
                points.addCheckIn(userId, coupleId + "/" + date + "/LEGACY", date + " · 每日打卡");
            }
        }

        SukiLogEntry saved = logMapper.selectOne(new LambdaQueryWrapper<SukiLogEntry>()
                .eq(SukiLogEntry::getCoupleId, coupleId)
                .eq(SukiLogEntry::getUserId, userId)
                .eq(SukiLogEntry::getLogDate, date));
        if (saved == null)
        {
            throw new IllegalStateException("保存后未找到日记记录");
        }
        return toEntry(saved, media.getDurationMs());
    }

    @Override
    public DayResponse day(long coupleId, LocalDate date)
    {
        List<SukiLogEntry> rows = logMapper.selectList(new LambdaQueryWrapper<SukiLogEntry>()
                .eq(SukiLogEntry::getCoupleId, coupleId)
                .eq(SukiLogEntry::getLogDate, date)
                .orderByAsc(SukiLogEntry::getUserId));
        Map<String, Integer> durations = durations(rows);
        List<EntryResponse> entries = rows.stream()
                .map(entry -> toEntry(entry, durations.get(entry.getMediaId())))
                .toList();
        return new DayResponse(date, entries.size() == 2, entries);
    }

    @Override
    public List<CalendarEntryResponse> calendar(long coupleId, YearMonth month)
    {
        return logMapper.selectList(new LambdaQueryWrapper<SukiLogEntry>()
                        .eq(SukiLogEntry::getCoupleId, coupleId)
                        .between(SukiLogEntry::getLogDate, month.atDay(1), month.atEndOfMonth())
                        .orderByAsc(SukiLogEntry::getLogDate)
                        .orderByAsc(SukiLogEntry::getUserId))
                .stream()
                .map(entry -> new CalendarEntryResponse(entry.getLogDate(), entry.getUserId(),
                        Mood.valueOf(entry.getMood())))
                .toList();
    }

    private Map<String, Integer> durations(List<SukiLogEntry> rows)
    {
        List<String> mediaIds = rows.stream().map(SukiLogEntry::getMediaId).distinct().toList();
        if (mediaIds.isEmpty())
        {
            return Map.of();
        }
        Map<String, Integer> durations = new HashMap<>();
        for (SukiMedia media : mediaMapper.selectBatchIds(mediaIds))
        {
            durations.put(media.getMediaId(), media.getDurationMs());
        }
        return durations;
    }

    private static LambdaUpdateWrapper<SukiLogEntry> entryUpdate(long coupleId, long userId, LocalDate date,
            Mood mood, String note, String mediaId)
    {
        return new LambdaUpdateWrapper<SukiLogEntry>()
                .eq(SukiLogEntry::getCoupleId, coupleId)
                .eq(SukiLogEntry::getUserId, userId)
                .eq(SukiLogEntry::getLogDate, date)
                .set(SukiLogEntry::getMood, mood.name())
                .set(SukiLogEntry::getNote, note)
                .set(SukiLogEntry::getMediaId, mediaId)
                .setSql("updated_at = UTC_TIMESTAMP(3)");
    }

    private EntryResponse toEntry(SukiLogEntry entry, Integer durationMs)
    {
        return new EntryResponse(entry.getUserId(), entry.getLogDate(), Mood.valueOf(entry.getMood()),
                entry.getNote(), entry.getMediaId(), durationMs, TimeSupport.toInstant(entry.getUpdatedAt()));
    }
}
