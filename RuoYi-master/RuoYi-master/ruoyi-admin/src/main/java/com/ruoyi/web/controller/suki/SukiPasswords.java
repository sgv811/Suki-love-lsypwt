package com.ruoyi.web.controller.suki;

import java.io.Console;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class SukiPasswords
{
    private static final int ITERATIONS = 600_000;
    private static final HexFormat HEX = HexFormat.of();
    private static final SecureRandom RANDOM = new SecureRandom();

    private SukiPasswords() {}

    static boolean matches(String password, String stored)
    {
        String[] parts = stored.split("\\$", -1);
        if (parts.length != 3 || !"pbkdf2-sha256".equals(parts[0])
                || !parts[1].matches("[0-9a-f]{32}") || !parts[2].matches("[0-9a-f]{64}"))
        {
            return false;
        }
        char[] chars = password.toCharArray();
        try
        {
            return MessageDigest.isEqual(HEX.parseHex(parts[2]), derive(chars, HEX.parseHex(parts[1])));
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

    static String hash(String password)
    {
        char[] chars = password.toCharArray();
        try
        {
            return encode(chars);
        }
        finally
        {
            Arrays.fill(chars, '\0');
        }
    }

    private static String encode(char[] password)
    {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return "pbkdf2-sha256$" + HEX.formatHex(salt) + "$" + HEX.formatHex(derive(password, salt));
    }

    public static void main(String[] args)
    {
        Console console = System.console();
        if (console == null) throw new IllegalStateException("请在交互式终端运行");
        char[] password = console.readPassword("App 账号密码：");
        if (password == null) return;
        try
        {
            if (password.length == 0)
            {
                throw new IllegalArgumentException("请输入密码");
            }
            console.printf("%s%n", encode(password));
        }
        finally
        {
            Arrays.fill(password, '\0');
        }
    }
}
