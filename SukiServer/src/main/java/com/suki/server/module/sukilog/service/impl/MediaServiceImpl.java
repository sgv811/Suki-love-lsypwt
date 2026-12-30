package com.suki.server.module.sukilog.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.framework.storage.FileStorage;
import com.suki.server.framework.storage.StagedFile;
import com.suki.server.framework.storage.StorageResource;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.SignedObjectStorage.ReadLink;
import com.suki.server.module.sukilog.domain.MediaTypes;
import com.suki.server.module.sukilog.dto.response.MediaReceiptResponse;
import com.suki.server.module.sukilog.entity.SukiLogEntry;
import com.suki.server.module.sukilog.entity.SukiMedia;
import com.suki.server.module.sukilog.mapper.SukiLogEntryMapper;
import com.suki.server.module.sukilog.mapper.SukiMediaMapper;
import com.suki.server.module.sukilog.service.MediaService;
import com.suki.server.module.sukilog.support.VideoStaging;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * SukiLog 视频服务实现。业务规则在本层，存储细节由 FileStorage 负责。
 */
@Service
@RequiredArgsConstructor
public class MediaServiceImpl implements MediaService
{
    private final SukiMediaMapper mediaMapper;
    private final SukiLogEntryMapper logMapper;
    private final FileStorage fileStorage;
    private final SignedObjectStorage signedStorage;
    private final MediaProperties mediaProperties;
    private final JdbcTemplate jdbc;

    @Override
    public MediaReceiptResponse uploadVideo(long coupleId, long userId, String id, Integer durationMs,
            String contentType, long contentLength, InputStream body) throws IOException
    {
        Validators.videoId(id);
        if (durationMs != null && durationMs < 0)
        {
            throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, ApiMessages.DURATION_NEGATIVE);
        }
        String objectKey = "sukilog/videos/accounts/" + userId + "/" + id + ".mp4";
        try (StagedFile staged = VideoStaging.stage(contentType, contentLength,
                mediaProperties.getVideoMaxBytes(), body))
        {
            SukiMedia pending = new SukiMedia();
            pending.setMediaId(id);
            pending.setCoupleId(coupleId);
            pending.setOwnerId(userId);
            pending.setObjectKey(objectKey);
            pending.setContentHash(staged.hash());
            pending.setSizeBytes(staged.size());
            pending.setDurationMs(durationMs);
            pending.setStatus(0);
            pending.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
            try
            {
                mediaMapper.insert(pending);
            }
            catch (DuplicateKeyException ignored)
            {
                // 同一 UUID 重试时保留已有记录，后续核对大小与内容摘要。
            }

            SukiMedia media = ownedMedia(coupleId, userId, id);
            if (media == null)
            {
                throw mediaNotFound();
            }
            if (!Objects.equals(media.getSizeBytes(), staged.size())
                    || !MessageDigest.isEqual(media.getContentHash(), staged.hash()))
            {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.UPLOAD_CONTENT_MISMATCH,
                        ApiMessages.UPLOAD_CONTENT_MISMATCH);
            }
            if (!ready(media))
            {
                fileStorage.put(media.getObjectKey(), staged.file(), staged.size(), MediaTypes.VIDEO_MP4);
                mediaMapper.update(null, new LambdaUpdateWrapper<SukiMedia>()
                        .eq(SukiMedia::getMediaId, id)
                        .eq(SukiMedia::getOwnerId, userId)
                        .set(SukiMedia::getStatus, 1));
            }
            mediaMapper.update(null, new LambdaUpdateWrapper<SukiMedia>()
                    .eq(SukiMedia::getMediaId, id)
                    .eq(SukiMedia::getCoupleId, coupleId)
                    .eq(SukiMedia::getOwnerId, userId)
                    .setSql("created_at = UTC_TIMESTAMP()"));
            return new MediaReceiptResponse(id, media.getSizeBytes(), media.getDurationMs(), MediaTypes.VIDEO_MP4);
        }
    }

    @Override
    public void uploadVideoThumbnail(long coupleId, long userId, String id, byte[] image)
    {
        Validators.videoId(id);
        SukiMedia media = ownedMedia(coupleId, userId, id);
        if (media == null)
        {
            throw mediaNotFound();
        }
        if (!ready(media))
        {
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.MEDIA_NOT_READY, ApiMessages.MEDIA_NOT_READY);
        }
        VideoStaging.validateThumbnail(image, mediaProperties.getVideoThumbnailMaxBytes());
        String objectKey = "sukilog/videos/accounts/" + userId + "/" + id + "-thumb.jpg";
        fileStorage.putBytes(objectKey, image, MediaTypes.IMAGE_JPEG);
        mediaMapper.update(null, new LambdaUpdateWrapper<SukiMedia>()
                .eq(SukiMedia::getMediaId, id)
                .eq(SukiMedia::getCoupleId, coupleId)
                .eq(SukiMedia::getOwnerId, userId)
                .eq(SukiMedia::getStatus, 1)
                .set(SukiMedia::getThumbnailKey, objectKey));
    }

    @Override
    public ReadLink videoLink(long coupleId, long userId, String id)
    {
        return signedStorage.signRead(readableVideo(coupleId, userId, id).getObjectKey(), false);
    }

    @Override
    public ReadLink thumbnailLink(long coupleId, long userId, String id)
    {
        String key = readableVideo(coupleId, userId, id).getThumbnailKey();
        if (key == null) throw mediaNotFound();
        return signedStorage.signRead(key, false);
    }

    @Override
    public StorageResource openVideo(long coupleId, long userId, String id)
    {
        return fileStorage.open(readableVideo(coupleId, userId, id).getObjectKey());
    }

    private SukiMedia readableVideo(long coupleId, long userId, String id)
    {
        Validators.videoId(id);
        SukiMedia media = mediaMapper.selectById(id);
        if (media == null || media.getCoupleId() == null || media.getCoupleId() != coupleId || !ready(media))
        {
            throw mediaNotFound();
        }
        if (media.getOwnerId() == null || media.getOwnerId() != userId)
        {
            Long published = logMapper.selectCount(new LambdaQueryWrapper<SukiLogEntry>()
                    .eq(SukiLogEntry::getMediaId, id)
                    .eq(SukiLogEntry::getCoupleId, coupleId)
                    .eq(SukiLogEntry::getUserId, media.getOwnerId()));
            if (published == null || published == 0)
            {
                Boolean timelinePublished = jdbc.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM suki_log_timeline_entry
                        WHERE media_id=? AND couple_id=? AND user_id=?)
                        """, Boolean.class, id, coupleId, media.getOwnerId());
                if (!Boolean.TRUE.equals(timelinePublished)) throw mediaNotFound();
            }
        }
        return media;
    }

    private SukiMedia ownedMedia(long coupleId, long userId, String id)
    {
        return mediaMapper.selectOne(new LambdaQueryWrapper<SukiMedia>()
                .eq(SukiMedia::getMediaId, id)
                .eq(SukiMedia::getCoupleId, coupleId)
                .eq(SukiMedia::getOwnerId, userId));
    }

    private static boolean ready(SukiMedia media)
    {
        return media.getStatus() != null && media.getStatus() == 1;
    }

    private static ApiException mediaNotFound()
    {
        return new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_NOT_FOUND, ApiMessages.MEDIA_NOT_FOUND);
    }
}
