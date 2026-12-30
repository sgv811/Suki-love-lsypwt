package com.suki.server.module.sukilog.service;

import com.suki.server.framework.storage.StorageResource;
import com.suki.server.framework.storage.SignedObjectStorage.ReadLink;
import com.suki.server.module.sukilog.dto.response.MediaReceiptResponse;
import java.io.IOException;
import java.io.InputStream;

/**
 * SukiLog 视频上传、缩略图与下载。
 */
public interface MediaService
{
    MediaReceiptResponse uploadVideo(long coupleId, long userId, String id, Integer durationMs,
            String contentType, long contentLength, InputStream body) throws IOException;

    void uploadVideoThumbnail(long coupleId, long userId, String id, byte[] image);

    ReadLink videoLink(long coupleId, long userId, String id);

    ReadLink thumbnailLink(long coupleId, long userId, String id);

    StorageResource openVideo(long coupleId, long userId, String id);
}
