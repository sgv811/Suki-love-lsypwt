package com.suki.server.module.sukilog.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.exception.ApiException;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;

class VideoStagingTest
{
    @Test
    void rejectsWrongContentType()
    {
        ApiException error = assertThrows(ApiException.class,
                () -> VideoStaging.stage("text/plain", 10, 100,
                        new ByteArrayInputStream(new byte[10])));
        assertEquals("INVALID_VIDEO", error.code());
        assertEquals(415, error.status().value());
    }

    @Test
    void requiresContentLength()
    {
        ApiException error = assertThrows(ApiException.class,
                () -> VideoStaging.stage("video/mp4", -1, 100,
                        new ByteArrayInputStream(new byte[10])));
        assertEquals(411, error.status().value());
    }

    @Test
    void rejectsInvalidMp4Header()
    {
        ApiException error = assertThrows(ApiException.class,
                () -> VideoStaging.stage("video/mp4", 20, 100,
                        new ByteArrayInputStream(new byte[20])));
        assertEquals("INVALID_VIDEO", error.code());
        assertEquals(415, error.status().value());
    }
}