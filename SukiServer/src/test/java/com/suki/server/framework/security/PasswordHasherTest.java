package com.suki.server.framework.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordHasherTest
{
    @Test
    void hashesAndVerifiesInLegacyFormat()
    {
        String hash = PasswordHasher.hash("suki-pass");
        assertTrue(hash.matches("pbkdf2-sha256\\$[0-9a-f]{32}\\$[0-9a-f]{64}"));
        assertTrue(PasswordHasher.matches("suki-pass", hash));
        assertFalse(PasswordHasher.matches("wrong-pass", hash));
    }

    @Test
    void rejectsMalformedStoredHashes()
    {
        assertFalse(PasswordHasher.matches("suki-pass", null));
        assertFalse(PasswordHasher.matches("suki-pass", "not-a-hash"));
        assertFalse(PasswordHasher.matches("suki-pass", "pbkdf2-sha256$abc$def"));
        assertFalse(PasswordHasher.matches("suki-pass", "bcrypt$" + "0".repeat(32) + "$" + "0".repeat(64)));
    }
}