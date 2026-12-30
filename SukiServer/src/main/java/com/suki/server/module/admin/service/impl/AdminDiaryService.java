package com.suki.server.module.admin.service.impl;

import com.suki.server.common.util.Validators;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminDiaryService
{
    private final JdbcTemplate jdbc;

    public List<DiaryEntry> month(long coupleId, String period)
    {
        YearMonth month = Validators.month(period);
        return between(coupleId, month.atDay(1), month.atEndOfMonth());
    }

    public List<DiaryEntry> day(long coupleId, LocalDate day)
    {
        return between(coupleId, day, day);
    }

    public List<DiaryMember> members(long coupleId)
    {
        return jdbc.query("""
                SELECT m.member_slot,m.user_id,u.nickname
                FROM suki_couple_member m JOIN suki_user u ON u.user_id=m.user_id
                WHERE m.couple_id=? ORDER BY m.member_slot
                """, (row, index) -> new DiaryMember(row.getInt("member_slot"), row.getString("user_id"),
                        row.getString("nickname")), coupleId);
    }

    public List<CalendarDay> calendar(long coupleId, YearMonth month)
    {
        LocalDate from = month.atDay(1);
        LocalDate through = month.atEndOfMonth();
        return jdbc.query("""
                SELECT d.log_date,COUNT(*) AS total,
                       MIN(CASE WHEN m.status=1 AND m.thumbnail_key IS NOT NULL THEN d.media_id END) AS cover_id
                FROM (
                  SELECT log_date,media_id FROM suki_log_entry WHERE couple_id=? AND log_date BETWEEN ? AND ?
                  UNION ALL
                  SELECT log_date,media_id FROM suki_log_timeline_entry WHERE couple_id=? AND log_date BETWEEN ? AND ?
                ) d LEFT JOIN suki_media m ON m.media_id=d.media_id
                GROUP BY d.log_date ORDER BY d.log_date DESC
                """, (row, index) -> new CalendarDay(row.getString("log_date"), row.getInt("total"),
                        row.getString("cover_id")), coupleId, from, through, coupleId, from, through);
    }

    private List<DiaryEntry> between(long coupleId, LocalDate from, LocalDate through)
    {
        return jdbc.query("""
                SELECT d.log_date, d.user_id, u.nickname, d.mood, d.note, d.media_id,
                       m.status AS video_status, m.thumbnail_key IS NOT NULL AS has_thumbnail
                FROM suki_log_entry d
                JOIN suki_user u ON u.user_id=d.user_id
                LEFT JOIN suki_media m ON m.media_id=d.media_id AND m.couple_id=d.couple_id AND m.owner_id=d.user_id
                WHERE d.couple_id=? AND d.log_date BETWEEN ? AND ?
                ORDER BY d.log_date DESC, d.user_id
                """, (row, index) -> new DiaryEntry(
                        row.getString("log_date"), row.getString("user_id"), row.getString("nickname"),
                        row.getString("mood"), row.getString("note"), row.getString("media_id"),
                        row.getInt("video_status") == 1, row.getBoolean("has_thumbnail")),
                coupleId, from, through);
    }

    public record DiaryEntry(String date, String userId, String nickname, String mood,
                             String note, String mediaId, boolean videoReady, boolean hasThumbnail) {}
    public record CalendarDay(String date, int total, String coverId) {}
    public record DiaryMember(int slot, String userId, String nickname) {}
}
