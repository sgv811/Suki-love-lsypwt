package com.suki.server.module.album.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.exception.ApiException;
import org.junit.jupiter.api.Test;

class JpegValidatorTest
{
    @Test
    void rejectsBytesThatAreNotJpeg()
    {
        ApiException error = assertThrows(ApiException.class,
                () -> JpegValidator.validate(new byte[] { 1, 2, 3, 4 }));
        assertEquals("INVALID_ALBUM_REQUEST", error.code());
        assertEquals(400, error.status().value());
    }
}