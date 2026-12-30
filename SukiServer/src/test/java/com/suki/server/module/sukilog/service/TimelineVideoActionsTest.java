package com.suki.server.module.sukilog.service;

import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.facade.AuthContext;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.points.service.impl.PointsService;
import com.suki.server.module.sukilog.controller.TimelineController;
import com.suki.server.module.sukilog.domain.Mood;
import com.suki.server.module.sukilog.mapper.CheckInStatsStore;
import com.suki.server.module.sukilog.service.impl.TimelineService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class TimelineVideoActionsTest
{
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDate DATE = LocalDate.now(ZoneOffset.UTC).minusDays(2);
    private static final String MINE = "01234567-1234-1234-1234-012345678900";
    private static final String PARTNER = "01234567-1234-1234-1234-012345678901";
    private static final String RETAKE = "01234567-1234-1234-1234-012345678902";
    private static final LocalDateTime CAPTURE = DATE.atTime(8, 11);

    private TimelineService timeline;
    private JdbcTemplate jdbc;
    private CheckInStatsStore checkInStats;
    private PointsService points;

    @BeforeEach
    void prepare()
    {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR '"
                + TimelineVideoActionsTest.class.getName() + ".utcTimestamp'");
        jdbc.execute("CREATE TABLE suki_couple (couple_id BIGINT PRIMARY KEY, time_zone VARCHAR(40))");
        jdbc.execute("CREATE TABLE suki_user (user_id BIGINT PRIMARY KEY, nickname VARCHAR(40), points BIGINT DEFAULT 0)");
        jdbc.execute("""
                CREATE TABLE suki_points_entry (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT, kind VARCHAR(24), delta BIGINT,
                    reason VARCHAR(200), check_in_key VARCHAR(64), admin_id BIGINT, request_id VARCHAR(36),
                    created_at TIMESTAMP(3), UNIQUE (user_id, request_id)
                )
                """);
        jdbc.execute("""
                CREATE TABLE suki_media (
                    media_id VARCHAR(36) PRIMARY KEY, status INT, thumbnail_key VARCHAR(80), couple_id BIGINT, owner_id BIGINT
                )
                """);
        jdbc.execute("CREATE TABLE suki_couple_member (user_id BIGINT PRIMARY KEY, couple_id BIGINT, member_slot INT)");
        jdbc.execute("CREATE TABLE suki_log_entry (couple_id BIGINT, user_id BIGINT, log_date DATE)");
        jdbc.execute("""
                CREATE TABLE suki_log_check_in_stats (
                    couple_id BIGINT PRIMARY KEY, member1_count BIGINT, member2_count BIGINT, shared_days BIGINT
                )
                """);
        jdbc.execute("CREATE TABLE suki_log_timeline_mode (couple_id BIGINT, effective_log_date DATE, mode VARCHAR(8))");
        jdbc.execute("""
                CREATE TABLE suki_log_timeline_entry (
                    couple_id BIGINT, log_date DATE, slot_index INT, user_id BIGINT, mode VARCHAR(8), mood VARCHAR(16),
                    note VARCHAR(500), media_id VARCHAR(36), revision BIGINT, captured_at TIMESTAMP(3), updated_at TIMESTAMP(3),
                    layout_version INT DEFAULT 2,
                    PRIMARY KEY (couple_id, log_date, slot_index, user_id, mode)
                )
                """);
        jdbc.update("INSERT INTO suki_couple VALUES (1, 'UTC')");
        jdbc.update("INSERT INTO suki_user (user_id,nickname) VALUES (1, 'mine'), (2, 'partner')");
        jdbc.update("INSERT INTO suki_couple_member VALUES (1, 1, 1), (2, 1, 2)");
        jdbc.update("INSERT INTO suki_media VALUES (?,1,NULL,1,1), (?,1,NULL,1,2), (?,1,NULL,1,1)", MINE, PARTNER, RETAKE);
        jdbc.update("""
                INSERT INTO suki_log_timeline_entry
                    (couple_id,log_date,slot_index,user_id,mode,mood,note,media_id,revision,captured_at,updated_at)
                VALUES
                    (1, ?, 8, 1, 'HOURLY', 'Calm', 'before', ?, 1, ?, NULL),
                    (1, ?, 8, 2, 'HOURLY', 'Calm', 'partner', ?, 1, ?, NULL)
                """, DATE, MINE, CAPTURE, DATE, PARTNER, CAPTURE);
        jdbc.update("INSERT INTO suki_log_check_in_stats VALUES (1, 1, 1, 1)");
        checkInStats = new CheckInStatsStore(jdbc);
        points = new PointsService(jdbc);
        timeline = new TimelineService(jdbc, checkInStats, points);
    }

    public static LocalDateTime utcTimestamp(int precision)
    {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    @Test
    void checkInsUseStoredTotalsAndReadCaptureDateForTodayAcrossBothFormats()
    {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        jdbc.update("UPDATE suki_log_timeline_entry SET log_date=?, captured_at=?", yesterday, yesterday.atTime(16, 0));
        jdbc.update("UPDATE suki_log_timeline_entry SET captured_at=? WHERE user_id=1", today.atStartOfDay());
        jdbc.update("INSERT INTO suki_log_entry VALUES (1,1,?), (2,2,?)", yesterday.minusDays(2), today);
        checkInStats.recordAdded(1, 1, yesterday.minusDays(2));
        assertEquals(new TimelineService.CheckIns(today, 2, 1, 1, 0, true, false), timeline.checkIns(1, 1));
        jdbc.update("INSERT INTO suki_log_entry VALUES (1,2,?)", today);
        checkInStats.recordAdded(1, 2, today);
        assertEquals(new TimelineService.CheckIns(today, 2, 2, 1, 0, true, true), timeline.checkIns(1, 2));
        timeline.delete(1, 1, yesterday, 8, MINE, 1);
        assertEquals(new TimelineService.CheckIns(today, 1, 2, 0, 0, false, true), timeline.checkIns(1, 1));
    }

    @Test
    void checkInsReturnPointsAndZeroTotalsBeforeStatsAreCreated()
    {
        jdbc.update("DELETE FROM suki_log_check_in_stats WHERE couple_id=1");
        jdbc.update("UPDATE suki_user SET points=250 WHERE user_id=1");
        assertEquals(new TimelineService.CheckIns(LocalDate.now(UTC), 0, 0, 0, 250, false, false),
                timeline.checkIns(1, 1));
    }

    @Test
    void publishingNewNodeCountsOnceAndReplacingOrRetryingKeepsTheTotal()
    {
        jdbc.update("INSERT INTO suki_log_timeline_mode VALUES (1, ?, 'PERIODS')", DATE);
        var first = new TimelineService.Save(DATE.atTime(9, 5).toInstant(ZoneOffset.UTC), Mood.Calm, "", MINE, 0, 2);
        var retake = new TimelineService.Save(DATE.atTime(9, 6).toInstant(ZoneOffset.UTC), Mood.Happy, "", RETAKE, 1, 2);
        var nextPeriod = new TimelineService.Save(DATE.atTime(12, 5).toInstant(ZoneOffset.UTC), Mood.Calm, "", MINE, 0, 2);
        timeline.publish(1, 1, DATE, 25, first);
        timeline.publish(1, 1, DATE, 25, first);
        assertEquals(new CheckInStatsStore.Snapshot(UTC, 2, 1, 1, 100), checkInStats.snapshot(1, 1).orElseThrow());
        timeline.publish(1, 1, DATE, 26, nextPeriod);
        timeline.publish(1, 1, DATE, 25, retake);
        timeline.publish(1, 1, DATE, 25, retake);
        assertEquals(200, timeline.checkIns(1, 1).points());
        assertEquals(0, timeline.checkIns(1, 2).points());
        timeline.delete(1, 1, DATE, 25, RETAKE, 2);
        timeline.delete(1, 1, DATE, 25, RETAKE, 2);
        assertEquals(100, timeline.checkIns(1, 1).points());
        timeline.delete(1, 1, DATE, 26, MINE, 1);
        assertEquals(new CheckInStatsStore.Snapshot(UTC, 1, 1, 1, 0), checkInStats.snapshot(1, 1).orElseThrow());
        assertEquals(List.of(-100L, -100L, 100L, 100L),
                points.page(1, null).items().stream().map(PointsService.Entry::delta).toList());
    }

    @Test
    void grantIsIdempotentAndDeletingHistoricalVideoKeepsTheGrant()
    {
        String requestId = UUID.randomUUID().toString();
        assertEquals(new PointsService.Balance(250), points.grant(1, 2, 250, "纪念日活动", requestId));
        assertEquals(new PointsService.Balance(250), points.grant(1, 2, 250, "纪念日活动", requestId));
        assertThrows(ApiException.class, () -> points.grant(1, 2, 300, "纪念日活动", requestId));
        timeline.delete(1, 1, DATE, 8, MINE, 1);
        var page = points.page(1, null);
        assertEquals(250, page.balance());
        assertEquals(1, page.items().size());
        assertEquals("纪念日活动", page.items().get(0).reason());
        assertEquals(0, points.page(2, null).balance());
    }

    @Test
    void deletingCreditedVideoAfterAnAdminGrantReversesOnlyItsOwnAward()
    {
        var video = new TimelineService.Save(DATE.atTime(9, 5).toInstant(ZoneOffset.UTC), Mood.Calm, "", RETAKE, 0, 2);
        timeline.publish(1, 1, DATE, 9, video);
        assertEquals(new PointsService.Balance(350), points.grant(1, 2, 250, "纪念日活动", UUID.randomUUID().toString()));

        timeline.delete(1, 1, DATE, 9, RETAKE, 1);

        var page = points.page(1, null);
        assertEquals(250, page.balance());
        assertEquals(List.of("CHECK_IN_REMOVED", "ADMIN_GRANT", "CHECK_IN"),
                page.items().stream().map(PointsService.Entry::kind).toList());
        assertEquals(List.of(-100L, 250L, 100L), page.items().stream().map(PointsService.Entry::delta).toList());
    }

    @Test
    void deletingVideoRollsBackRecordStatsAndPointsTogether()
    {
        var tx = new TransactionTemplate(new JdbcTransactionManager(jdbc.getDataSource()));
        var newVideo = new TimelineService.Save(DATE.atTime(9, 5).toInstant(ZoneOffset.UTC), Mood.Calm, "", RETAKE, 0, 2);
        tx.executeWithoutResult(status -> timeline.publish(1, 1, DATE, 9, newVideo));
        tx.executeWithoutResult(status -> {
            timeline.delete(1, 1, DATE, 9, RETAKE, 1);
            assertEquals(new CheckInStatsStore.Snapshot(UTC, 1, 1, 1, 0), checkInStats.snapshot(1, 1).orElseThrow());
            status.setRollbackOnly();
        });
        assertEquals(new CheckInStatsStore.Snapshot(UTC, 2, 1, 1, 100), checkInStats.snapshot(1, 1).orElseThrow());
        assertEquals(1, points.page(1, null).items().size());
        assertEquals(3, timeline.day(1, DATE).entries().size());
    }

    @Test
    void moodUpdatePreservesCaptureAndDeleteOnlyRemovesOwnEntry()
    {
        var edit = new TimelineService.EditMood(Mood.Happy, "after", MINE, 1);
        var day = timeline.editMood(1L, 1L, DATE, 8, edit);
        var mine = day.entries().stream().filter(entry -> entry.userId().equals("1")).findFirst().orElseThrow();
        assertEquals(Mood.Happy, mine.mood());
        assertEquals("after", mine.note());
        assertEquals(MINE, mine.mediaId());
        assertEquals(CAPTURE.toInstant(ZoneOffset.UTC), mine.capturedAt());
        assertEquals(2, mine.revision());
        assertEquals(day, timeline.editMood(1L, 1L, DATE, 8, edit));

        assertThrows(ApiException.class, () -> timeline.delete(1L, 1L, DATE, 8, MINE, 1));
        assertThrows(ApiException.class, () -> timeline.delete(1L, 2L, DATE, 8, MINE, 2));
        var remaining = timeline.delete(1L, 1L, DATE, 8, MINE, 2);
        assertEquals(1, remaining.entries().size());
        assertEquals(PARTNER, remaining.entries().get(0).mediaId());
        assertEquals(remaining, timeline.delete(1L, 1L, DATE, 8, MINE, 2));
    }

    @Test
    void deleteRouteReturnsTheRemainingVideosForTheDay() throws Exception
    {
        AuthFacade auth = new AuthFacade()
        {
            @Override public long userId(String authorization) { throw new UnsupportedOperationException(); }
            @Override public AuthContext requireUser(String authorization) { throw new UnsupportedOperationException(); }
            @Override public CoupleContext requireCouple(String authorization) { return new CoupleContext(1L, 1L); }
        };
        var mvc = MockMvcBuilders.standaloneSetup(new TimelineController(timeline, auth)).build();
        mvc.perform(delete("/api/v2/sukilog/days/{date}/slots/{slot}/me", DATE, 8)
                        .param("mediaId", MINE).param("revision", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].mediaId").value(PARTNER));
        mvc.perform(get("/api/v2/sukilog/check-ins"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pointsBalance").value(0));
    }
}
