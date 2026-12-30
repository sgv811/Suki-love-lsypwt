package com.suki.server.module.album.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.Hashing;
import com.suki.server.common.util.TimeSupport;
import com.suki.server.common.util.Validators;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.module.album.domain.MediaState;
import com.suki.server.module.album.dto.response.AlbumListResponse;
import com.suki.server.module.album.dto.response.AlbumResponse;
import com.suki.server.module.album.dto.response.PhotoPageResponse;
import com.suki.server.module.album.dto.response.PhotoResponse;
import com.suki.server.module.album.entity.SukiAlbum;
import com.suki.server.module.album.entity.SukiAlbumObjectCleanup;
import com.suki.server.module.album.entity.SukiAlbumPhoto;
import com.suki.server.module.album.event.AlbumThumbnailRequested;
import com.suki.server.module.identity.facade.CoupleAccess;
import com.suki.server.module.identity.facade.UserDirectory;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.album.mapper.SukiAlbumMapper;
import com.suki.server.module.album.mapper.SukiAlbumObjectCleanupMapper;
import com.suki.server.module.album.mapper.SukiAlbumPhotoMapper;
import com.suki.server.module.album.service.AlbumService;
import com.suki.server.module.album.support.JpegValidator;
import com.suki.server.framework.storage.ImageStorage;
import com.suki.server.framework.storage.StorageError;
import com.suki.server.framework.storage.StorageException;
import com.suki.server.framework.storage.StorageResource;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 恋爱相册实现。除 OSS 清理队列的合并写入外，其余读写全部使用 MyBatis-Plus。
 */
@Slf4j
@Service
public class AlbumServiceImpl implements AlbumService
{
    private static final String JPEG_TYPE = "image/jpeg";
    private static final int THUMBNAIL_MAX_SIDE = 480;

    private final SukiAlbumMapper albumMapper;
    private final SukiAlbumPhotoMapper photoMapper;
    private final SukiAlbumObjectCleanupMapper cleanupMapper;
    private final UserDirectory userDirectory;
    private final CoupleAccess coupleAccess;
    private final ImageStorage imageStorage;
    private final MediaProperties properties;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    public AlbumServiceImpl(SukiAlbumMapper albumMapper, SukiAlbumPhotoMapper photoMapper,
            SukiAlbumObjectCleanupMapper cleanupMapper, UserDirectory userDirectory,
            CoupleAccess coupleAccess, ImageStorage imageStorage, MediaProperties properties,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager)
    {
        this.albumMapper = albumMapper;
        this.photoMapper = photoMapper;
        this.cleanupMapper = cleanupMapper;
        this.userDirectory = userDirectory;
        this.coupleAccess = coupleAccess;
        this.imageStorage = imageStorage;
        this.properties = properties;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public AlbumListResponse list(long coupleId)
    {
        List<SukiAlbum> albums = albumMapper.selectList(new LambdaQueryWrapper<SukiAlbum>()
                .eq(SukiAlbum::getCoupleId, coupleId)
                .orderByDesc(SukiAlbum::getCreatedAt)
                .orderByDesc(SukiAlbum::getAlbumId));
        if (albums.isEmpty())
        {
            return new AlbumListResponse(List.of(), 0, properties.getAlbumCapacity());
        }
        List<String> albumIds = albums.stream().map(SukiAlbum::getAlbumId).toList();
        List<SukiAlbumPhoto> ready = photoMapper.selectList(new LambdaQueryWrapper<SukiAlbumPhoto>()
                .select(SukiAlbumPhoto::getPhotoId, SukiAlbumPhoto::getAlbumId,
                        SukiAlbumPhoto::getCaptureDate, SukiAlbumPhoto::getUploadedAt)
                .in(SukiAlbumPhoto::getAlbumId, albumIds)
                .eq(SukiAlbumPhoto::getState, MediaState.READY)
                .orderByDesc(SukiAlbumPhoto::getCaptureDate)
                .orderByDesc(SukiAlbumPhoto::getUploadedAt)
                .orderByDesc(SukiAlbumPhoto::getPhotoId));
        Map<String, List<SukiAlbumPhoto>> photosByAlbum = ready.stream()
                .collect(Collectors.groupingBy(SukiAlbumPhoto::getAlbumId));
        List<AlbumResponse> responses = albums.stream().map(album ->
        {
            List<SukiAlbumPhoto> photos = photosByAlbum.getOrDefault(album.getAlbumId(), List.of());
            String coverId = photos.isEmpty() ? null : photos.get(0).getPhotoId();
            return new AlbumResponse(album.getAlbumId(), album.getName(), photos.size(), coverId);
        }).toList();
        return new AlbumListResponse(responses, ready.size(), properties.getAlbumCapacity());
    }

    @Override
    public AlbumResponse create(long coupleId, String name)
    {
        String validName = Validators.albumName(name);
        SukiAlbum album = new SukiAlbum();
        album.setAlbumId(UUID.randomUUID().toString());
        album.setCoupleId(coupleId);
        album.setName(validName);
        albumMapper.insert(album);
        return new AlbumResponse(album.getAlbumId(), validName, 0, null);
    }

    @Override
    public void rename(long coupleId, String albumId, String name)
    {
        requireAlbum(coupleId, albumId);
        String validName = Validators.albumName(name);
        albumMapper.update(null, new LambdaUpdateWrapper<SukiAlbum>()
                .eq(SukiAlbum::getAlbumId, albumId)
                .eq(SukiAlbum::getCoupleId, coupleId)
                .set(SukiAlbum::getName, validName));
    }

    @Override
    public PhotoPageResponse photos(long coupleId, String albumId, int page, int size)
    {
        SukiAlbum album = requireAlbum(coupleId, albumId);
        if (page < 1 || size < 1 || size > 100)
        {
            throw invalid(ApiMessages.PAGE_INVALID);
        }
        Long count = photoMapper.selectCount(new LambdaQueryWrapper<SukiAlbumPhoto>()
                .eq(SukiAlbumPhoto::getAlbumId, albumId)
                .eq(SukiAlbumPhoto::getState, MediaState.READY));
        long total = count == null ? 0 : count;
        long offset = (long) (page - 1) * size;
        List<SukiAlbumPhoto> rows = photoMapper.selectList(new LambdaQueryWrapper<SukiAlbumPhoto>()
                .eq(SukiAlbumPhoto::getAlbumId, albumId)
                .eq(SukiAlbumPhoto::getState, MediaState.READY)
                .orderByDesc(SukiAlbumPhoto::getCaptureDate)
                .orderByDesc(SukiAlbumPhoto::getUploadedAt)
                .orderByDesc(SukiAlbumPhoto::getPhotoId)
                .last("LIMIT " + size + " OFFSET " + offset));
        return new PhotoPageResponse(toPhotoResponses(rows, album), total, page, size);
    }

    @Override
    public void upload(long coupleId, long userId, String albumId, String photoId, LocalDate captureDate,
            long contentLength, InputStream body) throws IOException
    {
        requireAlbum(coupleId, albumId);
        Validators.albumId(photoId);
        if (captureDate == null || captureDate.getYear() < 1000 || captureDate.getYear() > 9999)
        {
            throw invalid(ApiMessages.CAPTURE_DATE_INVALID);
        }
        long maxBytes = properties.getPhotoMaxBytes();
        if (contentLength > maxBytes)
        {
            throw photoTooLarge();
        }
        byte[] bytes = body.readNBytes((int) maxBytes + 1);
        if (bytes.length > maxBytes)
        {
            throw photoTooLarge();
        }
        JpegValidator.validate(bytes);
        String hash = Hashing.sha256Hex(bytes);
        String objectKey = "albums/" + coupleId + "/" + albumId + "/" + photoId + "/" + UUID.randomUUID() + ".jpg";

        Boolean reserved = transaction.execute(status ->
        {
            coupleAccess.lockCouple(coupleId);
            LocalDateTime now = nowUtc();
            SukiAlbumPhoto existing = photoMapper.selectOne(new LambdaQueryWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .last("FOR UPDATE"));
            if (existing != null)
            {
                requireSameUpload(existing, albumId, userId, hash);
                if (existing.getState() == MediaState.READY)
                {
                    return false;
                }
                if (!due(existing.getUploadRetryAt(), now))
                {
                    throw uploadInProgress();
                }
                cleanupMapper.ensureQueued(existing.getObjectKey(), null);
                photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                        .eq(SukiAlbumPhoto::getPhotoId, photoId)
                        .eq(SukiAlbumPhoto::getState, MediaState.PENDING)
                        .set(SukiAlbumPhoto::getObjectKey, objectKey)
                        .set(SukiAlbumPhoto::getUpdatedAt, now)
                        .set(SukiAlbumPhoto::getUploadRetryAt, now.plusMinutes(5)));
            }
            else
            {
                long count = countActiveByCouple(coupleId);
                if (count >= properties.getAlbumCapacity())
                {
                    throw albumFull();
                }
                SukiAlbumPhoto pending = new SukiAlbumPhoto();
                pending.setPhotoId(photoId);
                pending.setAlbumId(albumId);
                pending.setUploaderId(userId);
                pending.setCaptureDate(captureDate);
                pending.setSizeBytes(bytes.length);
                pending.setContentSha256(hash);
                pending.setObjectKey(objectKey);
                pending.setState(MediaState.PENDING);
                pending.setUpdatedAt(now);
                pending.setUploadRetryAt(now.plusMinutes(5));
                try
                {
                    photoMapper.insert(pending);
                }
                catch (DuplicateKeyException error)
                {
                    throw photoIdConflict();
                }
            }
            cleanupMapper.ensureQueued(objectKey, now.plusHours(1));
            return true;
        });
        if (!Boolean.TRUE.equals(reserved))
        {
            return;
        }

        try
        {
            imageStorage.putBytes(objectKey, bytes, JPEG_TYPE);
        }
        catch (StorageException failure)
        {
            LocalDateTime now = nowUtc();
            photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .eq(SukiAlbumPhoto::getObjectKey, objectKey)
                    .eq(SukiAlbumPhoto::getState, MediaState.PENDING)
                    .set(SukiAlbumPhoto::getUploadRetryAt, now)
                    .setSql("updated_at = updated_at"));
            cleanupMapper.defer(objectKey);
            throw storageError(failure);
        }

        Boolean published = transaction.execute(status ->
        {
            LocalDateTime now = nowUtc();
            int changed = photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .eq(SukiAlbumPhoto::getObjectKey, objectKey)
                    .eq(SukiAlbumPhoto::getState, MediaState.PENDING)
                    .gt(SukiAlbumPhoto::getUploadRetryAt, now)
                    .set(SukiAlbumPhoto::getState, MediaState.READY)
                    .set(SukiAlbumPhoto::getCaptureDate, captureDate)
                    .set(SukiAlbumPhoto::getUploadedAt, now)
                    .set(SukiAlbumPhoto::getUpdatedAt, now));
            if (changed == 0)
            {
                return false;
            }
            cleanupMapper.deleteById(objectKey);
            events.publishEvent(new AlbumThumbnailRequested(photoId));
            return true;
        });
        if (!Boolean.TRUE.equals(published))
        {
            cleanupMapper.defer(objectKey);
            throw photoUploadExpired();
        }
    }

    @Override
    public StorageResource openPhoto(long coupleId, String albumId, String photoId, boolean thumbnail)
    {
        requireAlbum(coupleId, albumId);
        SukiAlbumPhoto photo = photoMapper.selectById(photoId);
        if (photo == null || !albumId.equals(photo.getAlbumId()) || photo.getState() != MediaState.READY)
        {
            throw albumNotFound();
        }

        if (!thumbnail)
        {
            try
            {
                return imageStorage.open(photo.getObjectKey());
            }
            catch (StorageException failure)
            {
                throw storageError(failure);
            }
        }

        LocalDateTime now = nowUtc();
        boolean cleared = false;
        if (photo.getThumbnailKey() != null)
        {
            try
            {
                return imageStorage.open(photo.getThumbnailKey());
            }
            catch (StorageException failure)
            {
                if (failure.error() != StorageError.NOT_FOUND)
                {
                    throw storageError(failure);
                }
                int changed = photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                        .eq(SukiAlbumPhoto::getPhotoId, photoId)
                        .eq(SukiAlbumPhoto::getState, MediaState.READY)
                        .eq(SukiAlbumPhoto::getThumbnailKey, photo.getThumbnailKey())
                        .set(SukiAlbumPhoto::getThumbnailKey, null)
                        .set(SukiAlbumPhoto::getThumbnailRetryAt, now)
                        .setSql("updated_at = updated_at"));
                cleared = changed != 0;
            }
        }

        StorageResource resource;
        try
        {
            resource = imageStorage.openResized(photo.getObjectKey(), THUMBNAIL_MAX_SIDE);
        }
        catch (StorageException failure)
        {
            throw storageError(failure);
        }
        if (cleared || (photo.getThumbnailKey() == null && due(photo.getThumbnailRetryAt(), now)))
        {
            events.publishEvent(new AlbumThumbnailRequested(photoId));
        }
        return resource;
    }

    @Override
    public void delete(long coupleId, String albumId, String photoId)
    {
        requireAlbum(coupleId, albumId);
        transaction.executeWithoutResult(status ->
        {
            SukiAlbumPhoto photo = photoMapper.selectOne(new LambdaQueryWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .last("FOR UPDATE"));
            if (photo == null || !albumId.equals(photo.getAlbumId())
                    || photo.getState() == MediaState.PENDING)
            {
                throw albumNotFound();
            }
            queuePhotoCleanup(photoId, photo);
        });
    }

    @Override
    public void generateThumbnail(String photoId)
    {
        ThumbnailWrite write = transaction.execute(status ->
        {
            SukiAlbumPhoto photo = photoMapper.selectOne(new LambdaQueryWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .last("FOR UPDATE"));
            LocalDateTime now = nowUtc();
            if (photo == null || photo.getState() != MediaState.READY
                    || photo.getThumbnailKey() != null || !due(photo.getThumbnailRetryAt(), now))
            {
                return null;
            }
            String target = thumbnailKey(photo.getObjectKey(), UUID.randomUUID() + ".jpg");
            LocalDateTime lease = now.plusMinutes(5);
            photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .set(SukiAlbumPhoto::getThumbnailRetryAt, lease)
                    .setSql("updated_at = updated_at"));
            cleanupMapper.ensureQueued(target, now.plusHours(1));
            return new ThumbnailWrite(photo.getObjectKey(), target, lease);
        });
        if (write == null)
        {
            return;
        }

        try
        {
            imageStorage.saveResized(write.source(), write.target(), THUMBNAIL_MAX_SIDE);
        }
        catch (StorageException failure)
        {
            log.warn("相册缩略图生成失败，照片 {}，{} {}", photoId, failure.error(), failure.getMessage());
            LocalDateTime now = nowUtc();
            photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .eq(SukiAlbumPhoto::getObjectKey, write.source())
                    .eq(SukiAlbumPhoto::getState, MediaState.READY)
                    .isNull(SukiAlbumPhoto::getThumbnailKey)
                    .eq(SukiAlbumPhoto::getThumbnailRetryAt, write.lease())
                    .set(SukiAlbumPhoto::getThumbnailRetryAt, now.plusMinutes(5))
                    .setSql("updated_at = updated_at"));
            cleanupMapper.defer(write.target());
            return;
        }

        Boolean published = transaction.execute(status ->
        {
            LocalDateTime now = nowUtc();
            int changed = photoMapper.update(null, new LambdaUpdateWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .eq(SukiAlbumPhoto::getObjectKey, write.source())
                    .eq(SukiAlbumPhoto::getState, MediaState.READY)
                    .isNull(SukiAlbumPhoto::getThumbnailKey)
                    .eq(SukiAlbumPhoto::getThumbnailRetryAt, write.lease())
                    .gt(SukiAlbumPhoto::getThumbnailRetryAt, now)
                    .set(SukiAlbumPhoto::getThumbnailKey, write.target())
                    .set(SukiAlbumPhoto::getThumbnailRetryAt, now)
                    .setSql("updated_at = updated_at"));
            if (changed == 0)
            {
                return false;
            }
            cleanupMapper.deleteById(write.target());
            return true;
        });
        if (!Boolean.TRUE.equals(published))
        {
            cleanupMapper.defer(write.target());
        }
    }

    @Override
    public void recoverPhotoCleanup()
    {
        if (!imageStorage.ready())
        {
            return;
        }
        LocalDateTime now = nowUtc();
        List<SukiAlbumPhoto> abandoned = photoMapper.selectList(new LambdaQueryWrapper<SukiAlbumPhoto>()
                .select(SukiAlbumPhoto::getPhotoId)
                .and(w -> w.nested(n -> n.eq(SukiAlbumPhoto::getState, MediaState.DELETING)
                                .lt(SukiAlbumPhoto::getUpdatedAt, now.minusMinutes(1)))
                        .or(n -> n.eq(SukiAlbumPhoto::getState, MediaState.PENDING)
                                .lt(SukiAlbumPhoto::getUpdatedAt, now.minusHours(1))
                                .le(SukiAlbumPhoto::getUploadRetryAt, now)))
                .orderByAsc(SukiAlbumPhoto::getUpdatedAt)
                .last("LIMIT 100"));
        for (SukiAlbumPhoto photo : abandoned)
        {
            try
            {
                recoverAbandonedPhoto(photo.getPhotoId());
            }
            catch (RuntimeException failure)
            {
                log.warn("相册照片回收失败，照片 {}，{}", photo.getPhotoId(), failure.getMessage());
            }
        }
        List<SukiAlbumObjectCleanup> due = cleanupMapper.selectList(
                new LambdaQueryWrapper<SukiAlbumObjectCleanup>()
                        .le(SukiAlbumObjectCleanup::getCleanupAt, now)
                        .orderByAsc(SukiAlbumObjectCleanup::getCleanupAt)
                        .orderByAsc(SukiAlbumObjectCleanup::getObjectKey)
                        .last("LIMIT 100"));
        for (SukiAlbumObjectCleanup entry : due)
        {
            try
            {
                removeQueuedObject(entry.getObjectKey());
            }
            catch (RuntimeException failure)
            {
                log.warn("相册对象清理失败，{}，{}", entry.getObjectKey(), failure.getMessage());
            }
        }
    }

    private void recoverAbandonedPhoto(String photoId)
    {
        transaction.executeWithoutResult(status ->
        {
            SukiAlbumPhoto photo = photoMapper.selectOne(new LambdaQueryWrapper<SukiAlbumPhoto>()
                    .eq(SukiAlbumPhoto::getPhotoId, photoId)
                    .last("FOR UPDATE"));
            if (photo == null || photo.getState() == MediaState.READY)
            {
                return;
            }
            LocalDateTime now = nowUtc();
            boolean abandoned = photo.getState() == MediaState.DELETING
                    || (photo.getState() == MediaState.PENDING
                            && photo.getUpdatedAt() != null
                            && photo.getUpdatedAt().isBefore(now.minusHours(1))
                            && (photo.getUploadRetryAt() == null
                                    || !photo.getUploadRetryAt().isAfter(now)));
            if (abandoned)
            {
                queuePhotoCleanup(photoId, photo);
            }
        });
    }

    private void queuePhotoCleanup(String photoId, SukiAlbumPhoto photo)
    {
        cleanupMapper.ensureQueued(photo.getObjectKey(), null);
        if (photo.getThumbnailKey() != null)
        {
            cleanupMapper.ensureQueued(photo.getThumbnailKey(), null);
        }
        String legacyFilename = photoId + ".jpg";
        if (photo.getObjectKey().endsWith("/" + legacyFilename))
        {
            cleanupMapper.ensureQueued(thumbnailKey(photo.getObjectKey(), legacyFilename),
                    photo.getThumbnailRetryAt());
        }
        photoMapper.deleteById(photoId);
    }

    private void removeQueuedObject(String key)
    {
        LocalDateTime now = nowUtc();
        LocalDateTime claimAt = now.plusMinutes(5);
        int claimed = cleanupMapper.update(null, new LambdaUpdateWrapper<SukiAlbumObjectCleanup>()
                .eq(SukiAlbumObjectCleanup::getObjectKey, key)
                .le(SukiAlbumObjectCleanup::getCleanupAt, now)
                .set(SukiAlbumObjectCleanup::getCleanupAt, claimAt));
        if (claimed == 0)
        {
            return;
        }
        try
        {
            imageStorage.delete(key);
            cleanupMapper.delete(new LambdaQueryWrapper<SukiAlbumObjectCleanup>()
                    .eq(SukiAlbumObjectCleanup::getObjectKey, key)
                    .eq(SukiAlbumObjectCleanup::getCleanupAt, claimAt));
        }
        catch (StorageException failure)
        {
            log.warn("相册 OSS 对象清理失败，等待重试，{} {}", failure.error(), failure.getMessage());
        }
    }

    private SukiAlbum requireAlbum(long coupleId, String albumId)
    {
        Validators.albumId(albumId);
        SukiAlbum album = albumMapper.selectById(albumId);
        if (album == null || album.getCoupleId() == null || album.getCoupleId() != coupleId)
        {
            throw albumNotFound();
        }
        return album;
    }

    private long countActiveByCouple(long coupleId)
    {
        List<String> albumIds = albumMapper.selectList(new LambdaQueryWrapper<SukiAlbum>()
                        .select(SukiAlbum::getAlbumId)
                        .eq(SukiAlbum::getCoupleId, coupleId))
                .stream().map(SukiAlbum::getAlbumId).toList();
        if (albumIds.isEmpty())
        {
            return 0;
        }
        Long count = photoMapper.selectCount(new LambdaQueryWrapper<SukiAlbumPhoto>()
                .in(SukiAlbumPhoto::getAlbumId, albumIds)
                .in(SukiAlbumPhoto::getState, MediaState.PENDING, MediaState.READY));
        return count == null ? 0 : count;
    }

    private List<PhotoResponse> toPhotoResponses(List<SukiAlbumPhoto> rows, SukiAlbum album)
    {
        if (rows.isEmpty())
        {
            return List.of();
        }
        Set<Long> uploaderIds = rows.stream().map(SukiAlbumPhoto::getUploaderId).collect(Collectors.toSet());
        Map<Long, String> names = userDirectory.nicknames(uploaderIds);
        return rows.stream().map(photo -> new PhotoResponse(photo.getPhotoId(), photo.getAlbumId(),
                album.getName(), album.getCoupleId(), photo.getUploaderId(),
                names.getOrDefault(photo.getUploaderId(), ""), null, photo.getCaptureDate(),
                TimeSupport.toInstant(photo.getUploadedAt()), photo.getSizeBytes())).toList();
    }

    private static void requireSameUpload(SukiAlbumPhoto previous, String albumId, long userId, String hash)
    {
        if (!previous.getAlbumId().equals(albumId) || previous.getUploaderId() != userId
                || !previous.getContentSha256().equals(hash) || previous.getState() == MediaState.DELETING)
        {
            throw photoIdConflict();
        }
    }

    private static String thumbnailKey(String sourceKey, String filename)
    {
        int separator = sourceKey.lastIndexOf('/') + 1;
        return sourceKey.substring(0, separator) + "thumb/" + filename;
    }

    private static boolean due(LocalDateTime value, LocalDateTime now)
    {
        return value == null || !value.isAfter(now);
    }

    private static LocalDateTime nowUtc()
    {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private static ApiException invalid(String message)
    {
        return new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_ALBUM_REQUEST, message);
    }

    private static ApiException albumNotFound()
    {
        return new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.ALBUM_NOT_FOUND, ApiMessages.ALBUM_NOT_FOUND);
    }

    private static ApiException photoTooLarge()
    {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, ApiErrorCode.PHOTO_TOO_LARGE, ApiMessages.PHOTO_TOO_LARGE);
    }

    private static ApiException albumFull()
    {
        return new ApiException(HttpStatus.CONFLICT, ApiErrorCode.ALBUM_FULL, ApiMessages.ALBUM_FULL);
    }

    private static ApiException photoIdConflict()
    {
        return new ApiException(HttpStatus.CONFLICT, ApiErrorCode.PHOTO_ID_CONFLICT, ApiMessages.PHOTO_ID_CONFLICT);
    }

    private static ApiException uploadInProgress()
    {
        return new ApiException(HttpStatus.CONFLICT, ApiErrorCode.PHOTO_UPLOAD_IN_PROGRESS,
                ApiMessages.PHOTO_UPLOAD_IN_PROGRESS);
    }

    private static ApiException photoUploadExpired()
    {
        return new ApiException(HttpStatus.CONFLICT, ApiErrorCode.PHOTO_UPLOAD_EXPIRED,
                ApiMessages.PHOTO_UPLOAD_EXPIRED);
    }

    private static ApiException storageError(StorageException failure)
    {
        if (failure.error() == StorageError.NOT_FOUND)
        {
            return albumNotFound();
        }
        HttpStatus status = failure.error() == StorageError.NOT_CONFIGURED
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
        return new ApiException(status, ApiErrorCode.OSS_UNAVAILABLE, ApiMessages.PHOTO_STORAGE_UNAVAILABLE);
    }

    private record ThumbnailWrite(String source, String target, LocalDateTime lease)
    {
    }
}