package com.suki.server.common.constant;

/**
 * 面向客户端的中文提示，文案与旧后端保持一致。
 */
public final class ApiMessages
{
    public static final String LOGIN_FAILED = "账号或密码错误";
    public static final String REFRESH_EXPIRED = "登录会话已失效";
    public static final String ACCESS_INVALID = "访问令牌无效或已过期";
    public static final String REFRESH_CONFLICT = "刷新已由另一请求完成";
    public static final String ACCOUNT_UNAVAILABLE = "账号已停用或不存在";
    public static final String COUPLE_REQUIRED = "请先绑定情侣空间";
    public static final String COUPLE_ALREADY_BOUND = "该账号已绑定情侣空间";
    public static final String USERNAME_FORMAT = "账号应为 3 到 32 位字母、数字、下划线、点或连字符";
    public static final String PASSWORD_REQUIRED = "请输入密码";
    public static final String INVITE_CODE_FORMAT = "邀请码必须为四位数字";
    public static final String USERNAME_TAKEN = "该账号已注册，可以直接登录";
    public static final String INVITE_IN_USE = "该邀请码正在使用，请换一个";
    public static final String INVITE_UNAVAILABLE = "暂时无法生成邀请码";
    public static final String INVITE_OWN_CODE = "不能使用自己创建的邀请码";
    public static final String INVITE_INVALID = "邀请码无效或已过期";
    public static final String RATE_LIMITED = "尝试次数过多，请稍后再试";
    public static final String REFRESH_REQUEST_ID_REQUIRED = "必须提供刷新请求 UUID";
    public static final String INVALID_REQUEST = "请求体或参数格式错误";
    public static final String SERVICE_UNAVAILABLE = "服务暂不可用，请稍后重试";
    public static final String SUKILOG_INVALID = "请选择心情，文字不能超过 500 字";
    public static final String DATE_FORMAT = "日期格式应为 YYYY-MM-DD";
    public static final String MONTH_FORMAT = "月份格式应为 YYYY-MM";
    public static final String VIDEO_ID_FORMAT = "视频 ID 必须为小写 UUID";
    public static final String DURATION_NEGATIVE = "录像时长不能为负数";
    public static final String ALBUM_NAME = "相册名称需要 1 到 80 个字";
    public static final String CAPTURE_DATE_INVALID = "拍摄日期无效";
    public static final String ALBUM_ID_FORMAT = "相册或照片 ID 必须为小写 UUID";
    public static final String PAGE_INVALID = "分页参数无效，每页最多 100 张";
    public static final String JPEG_INVALID = "文件必须为有效的 JPEG 图片";
    public static final String JPEG_TOO_LARGE_DIMENSION = "JPEG 图片尺寸过大";
    public static final String JPEG_UNDECODABLE = "JPEG 图片无法解码";
    public static final String PHOTO_TOO_LARGE = "单张照片不能超过 10 MB";
    public static final String ALBUM_FULL = "情侣空间的照片容量已满";
    public static final String PHOTO_ID_CONFLICT = "这个上传 ID 已被使用";
    public static final String PHOTO_UPLOAD_IN_PROGRESS = "这张照片正在上传，请稍后重试";
    public static final String PHOTO_UPLOAD_EXPIRED = "本次上传已过期，请重试";
    public static final String MEDIA_NOT_READY = "请先上传视频文件";
    public static final String UPLOAD_CONTENT_MISMATCH = "不同内容请使用新的上传 UUID";
    public static final String UPLOAD_NOT_READY = "请先完成视频上传";
    public static final String MEDIA_NOT_FOUND = "未找到可访问的视频";
    public static final String ALBUM_NOT_FOUND = "相册或照片不存在";
    public static final String PHOTO_STORAGE_UNAVAILABLE = "照片存储暂不可用，请稍后重试";
    public static final String VIDEO_TOO_LARGE = "视频不能超过 24 MiB";
    public static final String VIDEO_THUMBNAIL_INVALID = "缩略图必须为不超过 128 KiB 的 JPEG 图片";
    public static final String VIDEO_CONTENT_TYPE = "Content-Type 必须为 video/mp4";
    public static final String LENGTH_REQUIRED = "需要提供 Content-Length";
    public static final String VIDEO_EMPTY = "MP4 文件为空或不完整";
    public static final String VIDEO_FORMAT = "只支持标准 MP4 视频";
    public static final String VIDEO_LENGTH_MISMATCH = "MP4 文件长度与请求声明不一致";
    public static final String STORAGE_NOT_CONFIGURED = "文件服务尚未配置";
    public static final String OSS_UNAVAILABLE = "OSS 暂不可用";
    public static final String VIDEO_MISSING = "视频不存在";
    public static final String THUMBNAIL_INCOMPLETE = "相册缩略图读取不完整";
    public static final String THUMBNAIL_PROCESS_FAILED = "无法读取 OSS 图片处理响应";
    public static final String THUMBNAIL_NOT_SAVED = "OSS 未确认缩略图对象已保存";

    private ApiMessages()
    {
    }
}