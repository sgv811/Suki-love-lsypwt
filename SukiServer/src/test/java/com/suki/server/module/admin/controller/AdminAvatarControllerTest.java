package com.suki.server.module.admin.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.service.impl.UserAvatarService;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminAvatarControllerTest
{
    @Test
    void readsOnlySavedThumbnailsAndHandlesMissingUsers()
    {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:admin_avatars;DB_CLOSE_DELAY=-1");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE suki_user_avatar (user_id BIGINT PRIMARY KEY, thumbnail_image BLOB)");
        jdbc.update("INSERT INTO suki_user_avatar VALUES (?,?)", 7L, new byte[] { 1, 2, 3 });
        var controller = new AdminAvatarController(new UserAvatarService(jdbc));

        String expected = "data:image/jpeg;base64,AQID";
        assertEquals(expected, controller.me(7).getBody().url());
        assertNull(controller.me(8).getBody().url());
        assertEquals(Map.of(7L, expected), controller.thumbnails(List.of("7", "8", "7")).getBody());
        assertThrows(ApiException.class, () -> controller.thumbnails(List.of("invalid")));
        assertThrows(ApiException.class, () -> controller.thumbnails(Collections.nCopies(51, "7")));
    }
}
