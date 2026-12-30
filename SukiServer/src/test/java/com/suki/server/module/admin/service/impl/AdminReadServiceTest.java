package com.suki.server.module.admin.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminReadServiceTest
{
    @Test
    void overviewDistinguishesVisibleMediaFromPendingFilesAndCleanupTasks()
    {
        var jdbc = database();
        jdbc.execute("CREATE TABLE suki_user (user_id BIGINT, status INT, `role` VARCHAR(10))");
        jdbc.execute("INSERT INTO suki_user VALUES (1,1,'ADMIN'), (2,1,'USER'), (3,0,'ADMIN')");
        jdbc.execute("CREATE TABLE suki_couple (couple_id BIGINT)");
        jdbc.execute("INSERT INTO suki_couple VALUES (1), (2)");
        jdbc.execute("CREATE TABLE suki_couple_member (couple_id BIGINT, user_id BIGINT, member_slot INT)");
        jdbc.execute("INSERT INTO suki_couple_member VALUES (1,1,1), (1,2,2), (2,3,1)");
        jdbc.execute("CREATE TABLE suki_media (status INT, size_bytes BIGINT)");
        jdbc.execute("INSERT INTO suki_media VALUES (1,100), (0,200)");
        jdbc.execute("CREATE TABLE suki_album_photo (state INT, size_bytes BIGINT, thumbnail_key VARCHAR(20))");
        jdbc.execute("INSERT INTO suki_album_photo VALUES (1,10,'thumb'), (1,20,NULL), (0,30,NULL), (2,40,NULL)");
        for (String table : new String[] { "suki_log_timeline_entry", "suki_log_entry", "suki_album",
                "suki_album_object_cleanup", "suki_schema_version" })
        {
            jdbc.execute("CREATE TABLE " + table + " (version INT)");
        }
        jdbc.execute("INSERT INTO suki_log_timeline_entry VALUES (1), (2)");
        jdbc.execute("INSERT INTO suki_log_entry VALUES (1)");
        jdbc.execute("INSERT INTO suki_album VALUES (1)");
        jdbc.execute("INSERT INTO suki_album_object_cleanup VALUES (1), (2)");
        jdbc.execute("INSERT INTO suki_schema_version VALUES (11), (12)");

        var result = new AdminReadService(jdbc).overview();
        assertEquals(new AdminReadService.Summary(3, 2, 1, 1, 1, 1, 2, 1, 1, 2, 4, 6,
                1, 2, 2, 1, 1, 130, 2, 12), result);
    }

    @Test
    void pointsListFiltersBySourceAndReturnsLedgerIdsWithoutLosingPrecision()
    {
        var jdbc = database();
        jdbc.execute("CREATE TABLE suki_user (user_id BIGINT, username VARCHAR(30))");
        jdbc.execute("INSERT INTO suki_user VALUES (1, 'suki')");
        jdbc.execute("""
                CREATE TABLE suki_points_entry (id BIGINT, user_id BIGINT, kind VARCHAR(20), delta BIGINT,
                    reason VARCHAR(30), admin_id BIGINT, check_in_key VARCHAR(64), created_at TIMESTAMP)
                """);
        jdbc.execute("""
                INSERT INTO suki_points_entry VALUES
                (9,1,'CHECK_IN',100,'check in',NULL,'key',CURRENT_TIMESTAMP),
                (10,1,'ADMIN_GRANT',250,'grant',2,NULL,CURRENT_TIMESTAMP),
                (9007199254740993,1,'ADMIN_GRANT',300,'bonus',2,NULL,CURRENT_TIMESTAMP)
                """);
        var result = new AdminReadService(jdbc).list("points", 1, 10, "SuKi", Map.of("kind", "ADMIN_GRANT"));
        assertEquals(2, result.total());
        assertEquals("9007199254740993", result.items().get(0).get("entryId"));
        assertEquals("10", result.items().get(1).get("entryId"));
        assertEquals("300", result.items().get(0).get("delta"));
        assertEquals("2", result.items().get(0).get("adminId"));
        assertNull(result.items().get(0).get("checkInKey"));
    }

    private static JdbcTemplate database()
    {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        return new JdbcTemplate(source);
    }
}
