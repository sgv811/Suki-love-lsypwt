package com.suki.server.common.exception;

/**
 * 对客户端暴露的错误码，取值与旧后端保持完全一致。
 */
public final class ApiErrorCode
{
    public static final String INVALID_REQUEST = "INVALID_REQUEST";
    public static final String USERNAME_TAKEN = "USERNAME_TAKEN";
    public static final String ADMIN_REQUIRED = "ADMIN_REQUIRED";
    public static final String LOGIN_INVALID = "LOGIN_INVALID";
    public static final String ACCESS_INVALID = "ACCESS_INVALID";
    public static final String REFRESH_INVALID = "REFRESH_INVALID";
    public static final String REFRESH_ALREADY_ROTATED = "REFRESH_ALREADY_ROTATED";
    public static final String ACCOUNT_UNAVAILABLE = "ACCOUNT_UNAVAILABLE";
    public static final String COUPLE_REQUIRED = "COUPLE_REQUIRED";
    public static final String COUPLE_ALREADY_BOUND = "COUPLE_ALREADY_BOUND";
    public static final String INVITE_IN_USE = "INVITE_IN_USE";
    public static final String INVITE_UNAVAILABLE = "INVITE_UNAVAILABLE";
    public static final String INVITE_INVALID = "INVITE_INVALID";
    public static final String INVITE_OWN_CODE = "INVITE_OWN_CODE";
    public static final String RATE_LIMITED = "RATE_LIMITED";
    public static final String SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE";
    public static final String MEDIA_UNAVAILABLE = "MEDIA_UNAVAILABLE";
    public static final String OSS_UNAVAILABLE = "OSS_UNAVAILABLE";
    public static final String MEDIA_NOT_FOUND = "MEDIA_NOT_FOUND";
    public static final String MEDIA_NOT_READY = "MEDIA_NOT_READY";
    public static final String UPLOAD_NOT_READY = "UPLOAD_NOT_READY";
    public static final String UPLOAD_CONTENT_MISMATCH = "UPLOAD_CONTENT_MISMATCH";
    public static final String INVALID_VIDEO = "INVALID_VIDEO";
    public static final String INVALID_ALBUM_REQUEST = "INVALID_ALBUM_REQUEST";
    public static final String ALBUM_NOT_FOUND = "ALBUM_NOT_FOUND";
    public static final String ALBUM_FULL = "ALBUM_FULL";
    public static final String PHOTO_ID_CONFLICT = "PHOTO_ID_CONFLICT";
    public static final String PHOTO_UPLOAD_IN_PROGRESS = "PHOTO_UPLOAD_IN_PROGRESS";
    public static final String PHOTO_UPLOAD_EXPIRED = "PHOTO_UPLOAD_EXPIRED";
    public static final String PHOTO_TOO_LARGE = "PHOTO_TOO_LARGE";

    private ApiErrorCode()
    {
    }
}