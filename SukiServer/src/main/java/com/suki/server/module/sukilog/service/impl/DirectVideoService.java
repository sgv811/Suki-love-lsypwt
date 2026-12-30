package com.suki.server.module.sukilog.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.framework.security.RateLimiter;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.SignedObjectStorage.ObjectInfo;
import com.suki.server.framework.storage.SignedObjectStorage.UploadLink;
import com.suki.server.module.sukilog.domain.MediaTypes;
import com.suki.server.module.sukilog.dto.response.MediaReceiptResponse;
import com.suki.server.module.sukilog.entity.SukiMedia;
import com.suki.server.module.sukilog.mapper.SukiMediaMapper;
import com.suki.server.module.sukilog.support.VideoStaging;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DirectVideoService
{
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    private final SukiMediaMapper mediaMapper;
    private final SignedObjectStorage storage;
    private final MediaProperties limits;
    private final RateLimiter rateLimiter;

    public UploadGrant prepare(long coupleId, long userId, String id, boolean thumbnail, UploadRequest request)
    {
        Validators.videoId(id);
        validateRequest(thumbnail, request);
        rateLimiter.check("oss-video-upload", Long.toString(userId), 30, 60);
        SukiMedia media = find(coupleId, userId, id, false);
        if (media == null && !thumbnail)
        {
            SukiMedia pending = new SukiMedia();
            pending.setMediaId(id);
            pending.setCoupleId(coupleId);
            pending.setOwnerId(userId);
            pending.setObjectKey("sukilog/videos/accounts/" + userId + "/" + id + ".mp4");
            pending.setContentHash(HexFormat.of().parseHex(request.sha256()));
            pending.setSizeBytes(request.size());
            pending.setDurationMs(request.durationMs());
            pending.setStatus(0);
            try
            {
                mediaMapper.insert(pending);
            }
            catch (DuplicateKeyException ignored)
            {
                // Another upload may have reserved the same UUID.
            }
            media = find(coupleId, userId, id, false);
        }
        requireMedia(media, thumbnail);
        if (!thumbnail && (!Objects.equals(media.getSizeBytes(), request.size())
                || !MessageDigest.isEqual(media.getContentHash(), HexFormat.of().parseHex(request.sha256()))))
        {
            throw mismatch();
        }
        if (complete(media, thumbnail))
        {
            return new UploadGrant(null, null);
        }

        String uploadId = UUID.randomUUID().toString();
        UploadLink link = storage.signUpload(stagingKey(userId, id, thumbnail, uploadId),
                contentType(thumbnail), request.size(), request.contentMd5(), request.sha256());
        return new UploadGrant(uploadId, link);
    }

    @Transactional(rollbackFor = IOException.class)
    public MediaReceiptResponse confirm(long coupleId, long userId, String id, boolean thumbnail, String uploadId)
            throws IOException
    {
        Validators.videoId(id);
        if (!Validators.isUuid(uploadId))
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, "上传凭证无效");
        }
        SukiMedia media = find(coupleId, userId, id, true);
        requireMedia(media, thumbnail);
        if (!complete(media, thumbnail))
        {
            String source = stagingKey(userId, id, thumbnail, uploadId);
            ObjectInfo object = storage.inspect(source);
            if (!contentType(thumbnail).equals(object.type()) || object.etag() == null || object.etag().isBlank()
                    || object.sha256() == null || !SHA256.matcher(object.sha256()).matches())
            {
                throw mismatch();
            }
            if (thumbnail)
            {
                validateThumbnail(source, object);
                String target = "sukilog/videos/accounts/" + userId + "/" + id + "-thumb.jpg";
                storage.promote(source, target, object);
                mediaMapper.update(null, new LambdaUpdateWrapper<SukiMedia>()
                        .eq(SukiMedia::getMediaId, id)
                        .set(SukiMedia::getThumbnailKey, target));
            }
            else
            {
                if (object.size() != media.getSizeBytes()
                        || !MessageDigest.isEqual(media.getContentHash(), HexFormat.of().parseHex(object.sha256())))
                {
                    throw mismatch();
                }
                VideoStaging.validateMp4Header(storage.readRange(source, object, 0, 12), object.size());
                storage.promote(source, media.getObjectKey(), object);
                mediaMapper.update(null, new LambdaUpdateWrapper<SukiMedia>()
                        .eq(SukiMedia::getMediaId, id)
                        .set(SukiMedia::getStatus, 1)
                        .setSql("created_at = UTC_TIMESTAMP()"));
            }
        }
        return new MediaReceiptResponse(id, media.getSizeBytes(), media.getDurationMs(), MediaTypes.VIDEO_MP4);
    }

    private SukiMedia find(long coupleId, long userId, String id, boolean lock)
    {
        LambdaQueryWrapper<SukiMedia> query = new LambdaQueryWrapper<SukiMedia>()
                .eq(SukiMedia::getMediaId, id)
                .eq(SukiMedia::getCoupleId, coupleId)
                .eq(SukiMedia::getOwnerId, userId);
        if (lock)
        {
            query.last("FOR UPDATE");
        }
        return mediaMapper.selectOne(query);
    }

    private static void requireMedia(SukiMedia media, boolean thumbnail)
    {
        if (media == null)
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_UNAVAILABLE, ApiMessages.VIDEO_MISSING);
        }
        if (thumbnail && !complete(media, false))
        {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.MEDIA_NOT_READY, ApiMessages.UPLOAD_NOT_READY);
        }
    }

    private static boolean complete(SukiMedia media, boolean thumbnail)
    {
        return thumbnail ? media.getThumbnailKey() != null && !media.getThumbnailKey().isBlank()
                : Integer.valueOf(1).equals(media.getStatus());
    }

    private static String stagingKey(long userId, String id, boolean thumbnail, String uploadId)
    {
        return "sukilog/staging/" + userId + "/" + id + "/" + uploadId + (thumbnail ? ".jpg" : ".mp4");
    }

    private static String contentType(boolean thumbnail)
    {
        return thumbnail ? MediaTypes.IMAGE_JPEG : MediaTypes.VIDEO_MP4;
    }

    private void validateRequest(boolean thumbnail, UploadRequest request)
    {
        long limit = thumbnail ? limits.getVideoThumbnailMaxBytes() : limits.getVideoMaxBytes();
        if (thumbnail && (request.size() < 16 || request.size() > limit))
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_VIDEO, ApiMessages.VIDEO_THUMBNAIL_INVALID);
        }
        if (request.size() < 16)
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_VIDEO, ApiMessages.VIDEO_EMPTY);
        }
        if (request.size() > limit)
        {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, ApiErrorCode.INVALID_VIDEO, ApiMessages.VIDEO_TOO_LARGE);
        }
        if (request.sha256() == null || !SHA256.matcher(request.sha256()).matches()
                || !validMd5(request.contentMd5()) || (request.durationMs() != null && request.durationMs() < 0))
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, "上传摘要或时长无效");
        }
    }

    private static boolean validMd5(String encoded)
    {
        if (encoded == null || encoded.length() != 24)
        {
            return false;
        }
        try
        {
            byte[] decoded = Base64.getDecoder().decode(encoded);
            return decoded.length == 16 && encoded.equals(Base64.getEncoder().encodeToString(decoded));
        }
        catch (IllegalArgumentException error)
        {
            return false;
        }
    }

    private void validateThumbnail(String key, ObjectInfo object) throws IOException
    {
        if (object.size() < 16 || object.size() > limits.getVideoThumbnailMaxBytes())
        {
            throw mismatch();
        }
        byte[] start = storage.readRange(key, object, 0, 2);
        byte[] end = storage.readRange(key, object, object.size() - 2, 2);
        if (start.length != 2 || end.length != 2 || start[0] != (byte) 0xff || start[1] != (byte) 0xd8
                || end[0] != (byte) 0xff || end[1] != (byte) 0xd9)
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_VIDEO, ApiMessages.VIDEO_THUMBNAIL_INVALID);
        }
    }

    private static ApiException mismatch()
    {
        return new ApiException(HttpStatus.CONFLICT, ApiErrorCode.UPLOAD_CONTENT_MISMATCH,
                ApiMessages.UPLOAD_CONTENT_MISMATCH);
    }

    public record UploadRequest(long size, String sha256, String contentMd5, Integer durationMs) {}

    public record UploadGrant(String uploadId, UploadLink link) {}
}
