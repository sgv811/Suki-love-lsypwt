package com.suki.server.module.album.service;

import com.suki.server.framework.storage.StorageResource;
import com.suki.server.module.album.dto.response.AlbumListResponse;
import com.suki.server.module.album.dto.response.AlbumResponse;
import com.suki.server.module.album.dto.response.PhotoPageResponse;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;

/**
 * 恋爱相册。
 */
public interface AlbumService
{
    AlbumListResponse list(long coupleId);

    AlbumResponse create(long coupleId, String name);

    void rename(long coupleId, String albumId, String name);

    PhotoPageResponse photos(long coupleId, String albumId, int page, int size);

    void upload(long coupleId, long userId, String albumId, String photoId, LocalDate captureDate,
            long contentLength, InputStream body) throws IOException;

    StorageResource openPhoto(long coupleId, String albumId, String photoId, boolean thumbnail);

    void delete(long coupleId, String albumId, String photoId);

    void generateThumbnail(String photoId);

    void recoverPhotoCleanup();
}