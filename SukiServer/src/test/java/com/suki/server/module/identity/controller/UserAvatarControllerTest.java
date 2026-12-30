package com.suki.server.module.identity.controller;

import com.suki.server.framework.web.GlobalExceptionHandler;
import com.suki.server.module.identity.facade.AuthContext;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.identity.service.impl.UserAvatarService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserAvatarControllerTest
{
    private static final String ROOT = "/api/v1/avatars";

    @Test
    void uploadPublishesBothSizesAndLimitsPartnerToThumbnail() throws Exception
    {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE suki_user (user_id BIGINT PRIMARY KEY)");
        jdbc.execute("CREATE TABLE suki_couple_member (user_id BIGINT PRIMARY KEY, couple_id BIGINT)");
        jdbc.execute("""
                CREATE TABLE suki_user_avatar (
                    user_id BIGINT PRIMARY KEY, revision BIGINT NOT NULL,
                    normal_image MEDIUMBLOB NOT NULL, thumbnail_image BLOB NOT NULL)
                """);
        jdbc.update("INSERT INTO suki_user VALUES (1), (2), (3)");
        jdbc.update("INSERT INTO suki_couple_member VALUES (1, 10), (2, 10)");
        var auth = new AuthFacade()
        {
            @Override public long userId(String authorization) { return Long.parseLong(authorization); }
            @Override public AuthContext requireUser(String authorization)
            {
                long id = userId(authorization);
                return new AuthContext(id, id < 3 ? 10L : null);
            }
            @Override public CoupleContext requireCouple(String authorization) { throw new UnsupportedOperationException(); }
        };
        var mvc = MockMvcBuilders.standaloneSetup(new UserAvatarController(auth, new UserAvatarService(jdbc)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        var bytes = jpeg.toByteArray();

        mvc.perform(get(ROOT).param("viewer", "2").header(HttpHeaders.AUTHORIZATION, "2"))
                .andExpect(jsonPath("$.self.revision").value(0))
                .andExpect(jsonPath("$.partner.userId").value(1));
        mvc.perform(put(ROOT + "/me").param("viewer", "1").header(HttpHeaders.AUTHORIZATION, "2")
                        .contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isForbidden());
        mvc.perform(put(ROOT + "/me").param("viewer", "1").header(HttpHeaders.AUTHORIZATION, "1")
                        .contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(get(ROOT).param("viewer", "2").header(HttpHeaders.AUTHORIZATION, "2"))
                .andExpect(jsonPath("$.partner.revision").value(1));
        var full = mvc.perform(get(ROOT + "/1").param("viewer", "1").param("revision", "1")
                        .param("thumbnail", "false").header(HttpHeaders.AUTHORIZATION, "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var thumbnail = mvc.perform(get(ROOT + "/1").param("viewer", "2").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "2"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertEquals(512, ImageIO.read(new ByteArrayInputStream(full)).getWidth());
        assertEquals(128, ImageIO.read(new ByteArrayInputStream(thumbnail)).getWidth());
        mvc.perform(get(ROOT + "/1").param("viewer", "2").param("revision", "1")
                        .param("thumbnail", "false").header(HttpHeaders.AUTHORIZATION, "2"))
                .andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/1").param("viewer", "3").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "3"))
                .andExpect(status().isNotFound());
        mvc.perform(put(ROOT + "/me").param("viewer", "1").header(HttpHeaders.AUTHORIZATION, "1")
                        .contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(get(ROOT + "/1").param("viewer", "2").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "2"))
                .andExpect(status().isNotFound());
        mvc.perform(put(ROOT + "/me").param("viewer", "3").header(HttpHeaders.AUTHORIZATION, "3")
                        .contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
    }
}
