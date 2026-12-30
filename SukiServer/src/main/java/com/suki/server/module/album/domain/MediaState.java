package com.suki.server.module.album.domain;

/**
 * 相册照片状态。
 */
public final class MediaState
{
    /** 上传预占。 */
    public static final int PENDING = 0;
    /** 可见。 */
    public static final int READY = 1;
    /** 待删除。 */
    public static final int DELETING = 2;

    private MediaState()
    {
    }
}