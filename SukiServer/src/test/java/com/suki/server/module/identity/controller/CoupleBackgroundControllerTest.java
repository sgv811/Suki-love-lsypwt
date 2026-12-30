package com.suki.server.module.identity.controller;

import com.suki.server.framework.web.GlobalExceptionHandler;
import com.suki.server.module.identity.facade.AuthContext;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.identity.service.impl.CoupleBackgroundService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CoupleBackgroundControllerTest
{
    private static final String ROOT = "/api/v1/couple/backgrounds";

    @Test
    void partnersShareIndependentVersionsAndRestoreDefault()
            throws Exception
    {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("""
                CREATE TABLE suki_couple_background (
                    couple_id BIGINT NOT NULL, target VARCHAR(8) NOT NULL,
                    revision BIGINT NOT NULL, image MEDIUMBLOB NULL,
                    PRIMARY KEY (couple_id, target))
                """);
        var auth = new AuthFacade()
        {
            @Override public long userId(String token) { throw new UnsupportedOperationException(); }
            @Override public AuthContext requireUser(String token) { throw new UnsupportedOperationException(); }
            @Override public CoupleContext requireCouple(String token)
            {
                return switch (token)
                {
                    case "first" -> new CoupleContext(1L, 10L);
                    case "second" -> new CoupleContext(2L, 10L);
                    default -> new CoupleContext(3L, 20L);
                };
            }
        };
        var mvc = MockMvcBuilders.standaloneSetup(new CoupleBackgroundController(auth, new CoupleBackgroundService(jdbc)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(12, 16, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        byte[] bytes = jpeg.toByteArray();

        mvc.perform(get(ROOT).param("coupleId", "10").header(HttpHeaders.AUTHORIZATION, "first"))
                .andExpect(jsonPath("$.home.revision").value(0))
                .andExpect(header().string(HttpHeaders.ETAG, "\"0-0\""));
        mvc.perform(put(ROOT + "/home").param("coupleId", "10").param("revision", "0")
                        .header(HttpHeaders.AUTHORIZATION, "first").contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(get(ROOT).param("coupleId", "10").header(HttpHeaders.AUTHORIZATION, "second")
                        .header(HttpHeaders.IF_NONE_MATCH, "\"0-0\""))
                .andExpect(jsonPath("$.home.customImage").value(true)).andExpect(jsonPath("$.space.revision").value(0))
                .andExpect(header().string(HttpHeaders.ETAG, "\"1-0\""));
        mvc.perform(get(ROOT).param("coupleId", "10").header(HttpHeaders.AUTHORIZATION, "second")
                        .header(HttpHeaders.IF_NONE_MATCH, "\"1-0\""))
                .andExpect(status().isNotModified());
        mvc.perform(get(ROOT + "/home/image").param("coupleId", "10").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "second"))
                .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(put(ROOT + "/home").param("coupleId", "10").param("revision", "0")
                        .header(HttpHeaders.AUTHORIZATION, "second").contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BACKGROUND_VERSION_CONFLICT"));
        mvc.perform(put(ROOT + "/space").param("coupleId", "10").param("revision", "0")
                        .header(HttpHeaders.AUTHORIZATION, "second").contentType(MediaType.IMAGE_JPEG).content(bytes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(delete(ROOT + "/home").param("coupleId", "10").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "second"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.customImage").value(false));
        mvc.perform(get(ROOT).param("coupleId", "10").header(HttpHeaders.AUTHORIZATION, "first"))
                .andExpect(jsonPath("$.home.revision").value(2)).andExpect(jsonPath("$.space.customImage").value(true));
        mvc.perform(get(ROOT + "/home/image").param("coupleId", "10").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "first"))
                .andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/space/image").param("coupleId", "10").param("revision", "1")
                        .header(HttpHeaders.AUTHORIZATION, "other"))
                .andExpect(status().isConflict());
    }
}
