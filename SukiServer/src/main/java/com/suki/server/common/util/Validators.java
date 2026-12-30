package com.suki.server.common.util;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * 请求参数校验，规则与旧后端保持一致。
 */
public final class Validators
{
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9_.-]{3,32}");
    private static final Pattern INVITE_CODE = Pattern.compile("[0-9]{4}");
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern DATE = Pattern.compile("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}");
    private static final Pattern MONTH = Pattern.compile("[1-9][0-9]{3}-[0-9]{2}");

    private Validators()
    {
    }

    public static String username(String value)
    {
        String normalized = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(normalized).matches())
        {
            throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.USERNAME_FORMAT);
        }
        return normalized;
    }

    public static void password(String value)
    {
        if (value == null || value.isEmpty())
        {
            throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.PASSWORD_REQUIRED);
        }
    }

    public static void inviteCode(String code)
    {
        if (code == null || !INVITE_CODE.matcher(code).matches())
        {
            throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.INVITE_CODE_FORMAT);
        }
    }

    public static boolean isUuid(String value)
    {
        return value != null && UUID.matcher(value).matches();
    }

    public static void videoId(String value)
    {
        if (!isUuid(value))
        {
            throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.VIDEO_ID_FORMAT);
        }
    }

    public static LocalDate date(String value)
    {
        try
        {
            if (value != null && DATE.matcher(value).matches())
            {
                return LocalDate.parse(value);
            }
        }
        catch (DateTimeParseException ignored)
        {
        }
        throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.DATE_FORMAT);
    }

    public static YearMonth month(String value)
    {
        try
        {
            if (value != null && MONTH.matcher(value).matches())
            {
                return YearMonth.parse(value);
            }
        }
        catch (DateTimeParseException ignored)
        {
        }
        throw badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.MONTH_FORMAT);
    }

    public static String albumName(String value)
    {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80)
        {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_ALBUM_REQUEST, ApiMessages.ALBUM_NAME);
        }
        return name;
    }

    public static void albumId(String value)
    {
        if (!isUuid(value))
        {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_ALBUM_REQUEST, ApiMessages.ALBUM_ID_FORMAT);
        }
    }

    public static ApiException badRequest(String code, String message)
    {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}