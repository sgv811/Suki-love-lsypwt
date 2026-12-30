package com.suki.server.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.suki.server.common.exception.ApiException;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class ValidatorsTest
{
    @Test
    void normalizesUsernames()
    {
        assertEquals("suki_a", Validators.username("  Suki_A  "));
        assertThrows(ApiException.class, () -> Validators.username("ab"));
        assertThrows(ApiException.class, () -> Validators.username("中文账号"));
    }

    @Test
    void parsesDatesAndMonths()
    {
        assertEquals(LocalDate.of(2026, 12, 1), Validators.date("2026-12-01"));
        assertEquals(YearMonth.of(2026, 12), Validators.month("2026-12"));
        assertThrows(ApiException.class, () -> Validators.date("2026-13-01"));
        assertThrows(ApiException.class, () -> Validators.month("2026-1"));
    }

    @Test
    void validatesIdentifiers()
    {
        assertTrue(Validators.isUuid("01234567-89ab-cdef-0123-456789abcdef"));
        assertThrows(ApiException.class, () -> Validators.videoId("01234567-89AB-CDEF-0123-456789ABCDEF"));
        assertThrows(ApiException.class, () -> Validators.inviteCode("12a4"));
        assertEquals("旅行", Validators.albumName(" 旅行 "));
    }
}