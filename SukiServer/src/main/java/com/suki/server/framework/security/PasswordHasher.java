package com.suki.server.framework.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * PBKDF2 密码哈希，与旧后端格式完全兼容：
 * pbkdf2-sha256$&lt;32位十六进制盐&gt;$&lt;64位十六进制哈希&gt;。
 */
public final class PasswordHasher
{
    private static final int ITERATIONS = 600_000;
    private static final HexFormat HEX = HexFormat.of();
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher()
    {
    }

    public static String hash(String password)
    {
        char[] chars = password.toCharArray();
        try
        {
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            return "pbkdf2-sha256$" + HEX.formatHex(salt) + "$" + HEX.formatHex(derive(chars, salt));
        }
        finally
        {
            Arrays.fill(chars, '\0');
        }
    }

    public static boolean matches(String password, String stored)
    {
        if (stored == null)
        {
            return false;
        }
        String[] parts = stored.split("\\$", -1);
        if (parts.length != 3 || !"pbkdf2-sha256".equals(parts[0])
                || !parts[1].matches("[0-9a-f]{32}") || !parts[2].matches("[0-9a-f]{64}"))
        {
            return false;
        }
        char[] chars = password.toCharArray();
        try
        {
            byte[] expected = HEX.parseHex(parts[2]);
            return MessageDigest.isEqual(expected, derive(chars, HEX.parseHex(parts[1])));
        }
        finally
        {
            Arrays.fill(chars, '\0');
        }
    }

    private static byte[] derive(char[] password, byte[] salt)
    {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try
        {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        }
        catch (GeneralSecurityException error)
        {
            throw new IllegalStateException("PBKDF2 unavailable", error);
        }
        finally
        {
            spec.clearPassword();
        }
    }
}