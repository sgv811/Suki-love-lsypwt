package com.suki.server.module.admin.service.impl;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.SignedObjectStorage.ReadLink;
import com.suki.server.module.album.dto.response.PhotoPageResponse;
import com.suki.server.module.album.service.AlbumService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminPreviewService
{
    private final NamedParameterJdbcTemplate jdbc;
    private final SignedObjectStorage storage;
    private final AlbumService albums;

    public Map<String, ReadLink> previews(List<MediaRef> items)
    {
        if (items == null || items.size() > 50 || items.stream().anyMatch(item -> item == null
                || !("VIDEO".equals(item.type()) || "PHOTO".equals(item.type())) || !Validators.isUuid(item.id())))
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, "无效的媒体预览请求");
        }

        List<String> videos = ids(items, "VIDEO");
        List<String> photos = ids(items, "PHOTO");
        Map<String, ReadLink> results = new LinkedHashMap<>();
        if (!videos.isEmpty())
        {
            jdbc.query("""
                    SELECT media_id, thumbnail_key FROM suki_media
                    WHERE media_id IN (:ids) AND status=1 AND thumbnail_key IS NOT NULL AND thumbnail_key<>''
                    """, Map.of("ids", videos), row -> {
                results.put("VIDEO:" + row.getString("media_id"), storage.signRead(row.getString("thumbnail_key"), false));
            });
        }
        if (!photos.isEmpty())
        {
            jdbc.query("""
                    SELECT photo_id, thumbnail_key, object_key FROM suki_album_photo
                    WHERE photo_id IN (:ids) AND state=1
                    """, Map.of("ids", photos), row -> {
                String thumbnail = row.getString("thumbnail_key");
                boolean resize = thumbnail == null || thumbnail.isBlank();
                String key = resize ? row.getString("object_key") : thumbnail;
                results.put("PHOTO:" + row.getString("photo_id"), storage.signRead(key, resize));
            });
        }
        return results;
    }

    public ReadLink video(String id)
    {
        Validators.videoId(id);
        List<String> keys = jdbc.query("""
                SELECT object_key FROM suki_media WHERE media_id=:id AND status=1
                """, Map.of("id", id), (row, index) -> row.getString("object_key"));
        if (keys.isEmpty())
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_UNAVAILABLE, "视频尚不可用");
        }
        return storage.signRead(keys.get(0), false);
    }

    public ReadLink photo(String id)
    {
        Validators.albumId(id);
        List<String> keys = jdbc.query("""
                SELECT object_key FROM suki_album_photo WHERE photo_id=:id AND state=1
                """, Map.of("id", id), (row, index) -> row.getString("object_key"));
        if (keys.isEmpty())
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_UNAVAILABLE, "照片尚不可用");
        }
        return storage.signRead(keys.get(0), false);
    }

    public PhotoPageResponse albumPhotos(String id, int page, int size)
    {
        Validators.albumId(id);
        List<Long> coupleIds = jdbc.query("SELECT couple_id FROM suki_album WHERE album_id=:id",
                Map.of("id", id), (row, index) -> row.getLong("couple_id"));
        if (coupleIds.isEmpty())
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.INVALID_REQUEST, "没有找到相册");
        }
        return albums.photos(coupleIds.get(0), id, page, size);
    }

    private static List<String> ids(List<MediaRef> items, String type)
    {
        return items.stream().filter(item -> type.equals(item.type())).map(MediaRef::id).distinct().toList();
    }

    public record MediaRef(String type, String id) {}
}
