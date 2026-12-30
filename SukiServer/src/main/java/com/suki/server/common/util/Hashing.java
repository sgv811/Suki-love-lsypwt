package com.suki.server.common.util;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * SHA-256、HMAC 与随机令牌工具。
 */
public final class Hashing
{
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private Hashing()
    {
    }

    public static String sha256Hex(String value)
    {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] value)
    {
        return HEX.formatHex(sha256(value));
    }

    public static byte[] sha256(byte[] value)
    {
        try
        {
            return MessageDigest.getInstance("SHA-256").digest(value);
        }
        catch (GeneralSecurityException error)
        {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    public static String hmacSha256Base64Url(byte[] key, String input)
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return BASE64_URL.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.US_ASCII)));
        }
        catch (GeneralSecurityException error)
        {
            throw new IllegalStateException("HMAC-SHA256 unavailable", error);
        }
    }

    public static String randomBase64Url(int byteCount)
    {
        byte[] bytes = new byte[byteCount];
        RANDOM.nextBytes(bytes);
        return BASE64_URL.encodeToString(bytes);
    }

    public static boolean constantTimeEquals(byte[] left, byte[] right)
    {
        return MessageDigest.isEqual(left, right);
    }
}