package com.suki.server.module.sukilog.mapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CheckInStatsStore
{
    private final JdbcTemplate jdbc;

    public record Snapshot(ZoneId zone, long mine, long partner, long sharedDays, long points) {}

    public Optional<Snapshot> snapshot(long coupleId, long userId)
    {
        return jdbc.query("""
                SELECT c.time_zone,
                       CASE m.member_slot WHEN 1 THEN COALESCE(s.member1_count,0) ELSE COALESCE(s.member2_count,0) END,
                       CASE m.member_slot WHEN 1 THEN COALESCE(s.member2_count,0) ELSE COALESCE(s.member1_count,0) END,
                       COALESCE(s.shared_days,0), u.points
                FROM suki_couple_member m
                JOIN suki_couple c ON c.couple_id=m.couple_id
                JOIN suki_user u ON u.user_id=m.user_id
                LEFT JOIN suki_log_check_in_stats s ON s.couple_id=m.couple_id
                WHERE m.couple_id=? AND m.user_id=?
                """, (row, index) -> new Snapshot(ZoneId.of(row.getString(1)), row.getLong(2), row.getLong(3),
                        row.getLong(4), row.getLong(5)), coupleId, userId).stream().findFirst();
    }

    public void lockCouple(long coupleId)
    {
        jdbc.queryForObject("SELECT couple_id FROM suki_couple WHERE couple_id=? FOR UPDATE", Long.class, coupleId);
    }

    // Called after a successful insert while the caller holds the couple row lock.
    public void recordAdded(long coupleId, long userId, LocalDate date)
    {
        int slot = memberSlot(coupleId, userId);
        int first = slot == 1 ? 1 : 0;
        int second = slot == 2 ? 1 : 0;
        int shared = reachedSharedDayBoundary(coupleId, userId, date, 1) ? 1 : 0;
        jdbc.update("""
                INSERT INTO suki_log_check_in_stats (couple_id,member1_count,member2_count,shared_days)
                VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE member1_count=member1_count+?,
                                        member2_count=member2_count+?, shared_days=shared_days+?
                """, coupleId, first, second, shared, first, second, shared);
    }

    // Called after a successful delete while the caller holds the couple row lock.
    public void recordRemoved(long coupleId, long userId, LocalDate date)
    {
        int slot = memberSlot(coupleId, userId);
        int first = slot == 1 ? 1 : 0;
        int second = slot == 2 ? 1 : 0;
        int shared = reachedSharedDayBoundary(coupleId, userId, date, 0) ? 1 : 0;
        int changed = jdbc.update("""
                UPDATE suki_log_check_in_stats
                SET member1_count=member1_count-?, member2_count=member2_count-?, shared_days=shared_days-?
                WHERE couple_id=? AND member1_count>=? AND member2_count>=? AND shared_days>=?
                """, first, second, shared, coupleId, first, second, shared);
        if (changed != 1) throw new IllegalStateException("打卡统计缺失或不一致");
    }

    private int memberSlot(long coupleId, long userId)
    {
        int slot = jdbc.queryForObject("SELECT member_slot FROM suki_couple_member WHERE couple_id=? AND user_id=?",
                Integer.class, coupleId, userId);
        if (slot != 1 && slot != 2) throw new IllegalStateException("情侣空间成员位置无效");
        return slot;
    }

    private boolean reachedSharedDayBoundary(long coupleId, long userId, LocalDate date, int myRemaining)
    {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT COUNT(CASE WHEN user_id=? THEN 1 END)=?
                   AND COUNT(CASE WHEN user_id<>? THEN 1 END)>0
                FROM (
                    SELECT user_id FROM suki_log_timeline_entry WHERE couple_id=? AND log_date=?
                    UNION ALL
                    SELECT user_id FROM suki_log_entry WHERE couple_id=? AND log_date=?
                ) day_entries
                """, Boolean.class, userId, myRemaining, userId, coupleId, date, coupleId, date));
    }
}
