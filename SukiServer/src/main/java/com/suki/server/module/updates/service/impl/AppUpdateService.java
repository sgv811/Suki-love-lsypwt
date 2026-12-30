package com.suki.server.module.updates.service.impl;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.framework.storage.FileStorage;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.StorageResource;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Slf4j
@RequiredArgsConstructor
public class AppUpdateService
{
    private static final String PACKAGE_NAME = "com.suki.diary";
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private static final int MAX_PENDING_UPLOADS = 32;
    private static final String APK_TYPE = "application/vnd.android.package-archive";
    private static final String SELECT = """
            SELECT r.*, CASE WHEN p.current_release_id = r.id THEN 'PUBLISHED'
               WHEN r.withdrawn_at IS NOT NULL THEN 'WITHDRAWN'
               WHEN r.published_at IS NOT NULL THEN 'SUPERSEDED' ELSE 'DRAFT' END AS status
            FROM suki_app_release r JOIN suki_app_release_pointer p ON p.id = 1
            """;
    private static final RowMapper<Release> RELEASE = (r, row) -> new Release(r.getString("id"),
            r.getLong("version_code"), r.getString("version_name"), r.getInt("min_sdk"), r.getLong("size_bytes"),
            r.getString("sha256"), r.getString("object_key"), r.getString("notes"),
            r.getString("status"), r.getObject("created_at", LocalDateTime.class),
            r.getObject("published_at", LocalDateTime.class));
    private final JdbcTemplate jdbc;
    private final FileStorage files;
    private final SignedObjectStorage signed;
    private final Semaphore uploadSlot = new Semaphore(1);
    private final Map<String, PendingUpload> pendingUploads = new ConcurrentHashMap<>();
    private volatile ActiveUpload activeUpload;

    public record UploadProgress(String stage, long uploadedBytes, long totalBytes) {}
    public record DirectUpload(String id, String url, Map<String, String> headers, long expiresAt) {}

    private record PendingUpload(long uploaderId, String versionName, int versionCode,
                                 int minSdk, String notes, long bytes, long expiresAt) {}

    public synchronized DirectUpload beginDirectUpload(String filename, long bytes, String versionName,
            int versionCode, int minSdk, String notes, long uploaderId)
    {
        validateApk(filename, bytes);
        String name = validateVersion(versionName, versionCode, minSdk);
        String description = cleanNotes(notes);
        long now = Instant.now().getEpochSecond();
        pendingUploads.values().removeIf(upload -> upload.expiresAt() <= now);
        if (pendingUploads.size() >= MAX_PENDING_UPLOADS)
            throw error(HttpStatus.TOO_MANY_REQUESTS, "有太多安装包正在等待上传，请稍后重试");
        String id = UUID.randomUUID().toString();
        var signedPut = signed.signApkUpload(stagingKey(id), bytes);
        // Allow time to confirm an upload that finished near the PUT URL's expiration.
        pendingUploads.put(id, new PendingUpload(uploaderId, name, versionCode, minSdk,
                description, bytes, signedPut.expiresAt() + 300));
        return new DirectUpload(id, signedPut.url(), signedPut.headers(), signedPut.expiresAt());
    }

    public AdminRelease finishDirectUpload(String id, long uploaderId) throws IOException
    {
        if (!Validators.isUuid(id)) throw error(HttpStatus.BAD_REQUEST, "上传编号无效");
        if (!uploadSlot.tryAcquire()) throw error(HttpStatus.TOO_MANY_REQUESTS, "正在处理另一份安装包，请稍后再试");
        try
        {
            var saved = jdbc.query(SELECT + " WHERE r.id=? AND r.uploader_id=?", RELEASE, id, uploaderId)
                    .stream().findFirst();
            if (saved.isPresent()) return saved.get().admin();
            var pending = pendingUploads.get(id);
            if (pending == null || pending.uploaderId() != uploaderId || pending.expiresAt() <= Instant.now().getEpochSecond())
                throw error(HttpStatus.NOT_FOUND, "上传会话已失效，请重新上传");
            String staging = stagingKey(id);
            var object = signed.inspect(staging);
            if (object.size() != pending.bytes() || !APK_TYPE.equals(object.type())
                    || object.etag() == null || object.etag().isBlank())
                throw error(HttpStatus.CONFLICT, "OSS 中的安装包与申请的文件信息不符");
            String key = releaseKey(id);
            signed.promote(staging, key, object);
            // Verify the private final copy. A still-valid browser URL can only write to the staging key.
            MessageDigest digest = sha256();
            try (var resource = files.open(key); var input = new DigestInputStream(resource.stream(), digest))
            {
                if (resource.contentLength() != pending.bytes() || input.transferTo(OutputStream.nullOutputStream()) != pending.bytes())
                    throw error(HttpStatus.CONFLICT, "OSS 中的安装包大小不正确");
            }
            insertDraft(id, pending.versionCode(), pending.versionName(), pending.minSdk(), pending.bytes(),
                    digest, key, pending.notes(), uploaderId);
            pendingUploads.remove(id, pending);
            try
            {
                files.delete(staging);
            }
            catch (RuntimeException cleanup)
            {
                log.warn("Unable to delete completed APK staging object for {}", id);
            }
            return requireRelease(id).admin();
        }
        finally
        {
            uploadSlot.release();
        }
    }

    private static String stagingKey(String id) { return "app-updates/staging/" + id + ".bin"; }

    private static String releaseKey(String id) { return "app-updates/" + id + ".apk"; }

    private static final class ActiveUpload
    {
        private final String id;
        private final long uploaderId;
        private final long totalBytes;
        private volatile UploadProgress progress;

        ActiveUpload(String id, long uploaderId, long totalBytes)
        {
            this.id = id;
            this.uploaderId = uploaderId;
            this.totalBytes = totalBytes;
            progress = new UploadProgress("PREPARING", 0, totalBytes);
        }

        synchronized void stage(String stage)
        {
            progress = new UploadProgress(stage, "SAVING".equals(stage) ? totalBytes : 0, totalBytes);
        }

        synchronized void sent(long bytes)
        {
            if ("OSS".equals(progress.stage())) progress = new UploadProgress("OSS", bytes, totalBytes);
        }
    }

    public List<AdminRelease> list()
    {
        return jdbc.query(SELECT + " ORDER BY r.created_at DESC, r.id DESC", RELEASE).stream().map(Release::admin).toList();
    }

    public AdminRelease upload(MultipartFile apk, String versionName, int versionCode, int minSdk, String notes,
            long uploaderId) throws IOException
    {
        return upload(apk, versionName, versionCode, minSdk, notes, uploaderId, null);
    }

    public UploadProgress uploadProgress(String id, long uploaderId)
    {
        var upload = activeUpload;
        return upload != null && upload.uploaderId == uploaderId && upload.id.equals(id) ? upload.progress : null;
    }

    public AdminRelease upload(MultipartFile apk, String versionName, int versionCode, int minSdk, String notes,
            long uploaderId, String uploadId) throws IOException
    {
        if (uploadId != null && !Validators.isUuid(uploadId))
            throw error(HttpStatus.BAD_REQUEST, "上传编号无效");
        String name = validateVersion(versionName, versionCode, minSdk);
        String description = cleanNotes(notes);
        validateApk(apk.getOriginalFilename(), apk.getSize());
        if (!uploadSlot.tryAcquire()) throw error(HttpStatus.TOO_MANY_REQUESTS, "正在处理另一份安装包，请稍后再试");
        try
        {
            var upload = uploadId == null ? null : new ActiveUpload(uploadId, uploaderId, apk.getSize());
            activeUpload = upload;
            return storeDraft(apk, name, versionCode, minSdk, description, uploaderId, upload);
        }
        finally
        {
            activeUpload = null;
            uploadSlot.release();
        }
    }

    private static String validateVersion(String versionName, int versionCode, int minSdk)
    {
        String name = versionName == null ? "" : versionName.strip();
        if (name.isEmpty() || name.length() > 100)
            throw error(HttpStatus.BAD_REQUEST, "请输入 1 至 100 个字符的版本名称");
        if (versionCode <= 0)
            throw error(HttpStatus.BAD_REQUEST, "内部版本号必须是正整数");
        if (minSdk <= 0)
            throw error(HttpStatus.BAD_REQUEST, "最低 Android API 必须是正整数");
        return name;
    }

    private static void validateApk(String filename, long bytes)
    {
        if (bytes <= 0 || bytes > MAX_BYTES || filename == null || !filename.toLowerCase(java.util.Locale.ROOT).endsWith(".apk"))
            throw error(HttpStatus.BAD_REQUEST, "请选择不超过 128 MiB 的 APK");
    }

    private AdminRelease storeDraft(MultipartFile apk, String versionName, int versionCode, int minSdk, String notes,
            long uploaderId, ActiveUpload upload) throws IOException
    {
        var temp = Files.createTempFile("suki-app-release-", ".apk");
        try
        {
            MessageDigest digest = sha256();
            long bytes;
            try (var stream = new DigestInputStream(apk.getInputStream(), digest); var output = Files.newOutputStream(temp))
            {
                bytes = stream.transferTo(output);
            }
            if (bytes != apk.getSize() || bytes > MAX_BYTES)
                throw error(HttpStatus.BAD_REQUEST, "上传的 APK 文件大小不正确");
            String id = UUID.randomUUID().toString();
            String key = releaseKey(id);
            if (upload == null) files.put(key, temp, bytes, APK_TYPE);
            else
            {
                upload.stage("OSS");
                files.put(key, temp, bytes, APK_TYPE, upload::sent);
                upload.stage("SAVING");
            }
            insertDraft(id, versionCode, versionName, minSdk, bytes, digest, key, notes, uploaderId);
            return requireRelease(id).admin();
        }
        finally
        {
            Files.deleteIfExists(temp);
        }
    }

    private void insertDraft(String id, int versionCode, String versionName, int minSdk, long bytes,
            MessageDigest digest, String key, String notes, long uploaderId)
    {
        try
        {
            // Keep the legacy column compatible with existing databases and their historical fingerprints.
            jdbc.update("""
                    INSERT INTO suki_app_release (id,version_code,version_name,min_sdk,size_bytes,sha256,signer_sha256,object_key,notes,uploader_id)
                    VALUES (?,?,?,?,?,?,'',?,?,?)
                    """, id, versionCode, versionName, minSdk, bytes,
                    HexFormat.of().formatHex(digest.digest()), key, notes, uploaderId);
        }
        catch (DuplicateKeyException duplicate)
        {
            files.delete(key);
            throw error(HttpStatus.CONFLICT, "安装包记录冲突，请确认数据库已应用 v13 更新后重试");
        }
    }

    @Transactional
    public AdminRelease saveNotes(String id, String notes)
    {
        lockPublisher();
        Release release = requireRelease(id);
        if (!"DRAFT".equals(release.status()) && !release.notes().isBlank())
            throw error(HttpStatus.CONFLICT, "已发布过的更新说明只能在缺失时补填");
        jdbc.update("UPDATE suki_app_release SET notes=? WHERE id=?", cleanNotes(notes), id);
        return requireRelease(id).admin();
    }

    @Transactional
    public AdminRelease publish(String id)
    {
        long highest = lockPublisher();
        Release release = requireRelease(id);
        if ("PUBLISHED".equals(release.status())) return release.admin();
        if (release.notes().isBlank()) throw error(HttpStatus.BAD_REQUEST, "请填写更新说明后再发布");
        if (signed.inspect(release.key()).size() != release.size())
            throw error(HttpStatus.CONFLICT, "存储中的安装包与版本记录不一致");
        jdbc.update("UPDATE suki_app_release SET published_at=COALESCE(published_at,?), withdrawn_at=NULL WHERE id=?",
                LocalDateTime.now(ZoneOffset.UTC), id);
        jdbc.update("UPDATE suki_app_release_pointer SET current_release_id=?, highest_version_code=? WHERE id=1",
                id, Math.max(highest, release.versionCode()));
        return requireRelease(id).admin();
    }

    @Transactional
    public AdminRelease withdraw(String id)
    {
        lockPublisher();
        Release release = requireRelease(id);
        if ("WITHDRAWN".equals(release.status())) return release.admin();
        if (!"PUBLISHED".equals(release.status())) throw error(HttpStatus.CONFLICT, "只能撤回当前发布版本");
        jdbc.update("UPDATE suki_app_release_pointer SET current_release_id=NULL WHERE id=1");
        jdbc.update("UPDATE suki_app_release SET withdrawn_at=? WHERE id=?", LocalDateTime.now(ZoneOffset.UTC), id);
        return requireRelease(id).admin();
    }

    public PublicRelease latest()
    {
        return jdbc.query(SELECT + " WHERE r.id=p.current_release_id", RELEASE).stream().findFirst()
                .map(Release::manifest).orElse(null);
    }

    public ApkDownload openDownload(String id)
    {
        Release release = jdbc.query(SELECT + " WHERE r.id=p.current_release_id AND r.id=?", RELEASE, id)
                .stream().findFirst().orElseThrow(() -> error(HttpStatus.NOT_FOUND, "该版本未发布或已撤回"));
        String filename = "suki-" + release.versionCode() + ".apk";
        var redirect = signed.signApkDownload(release.key(), filename);
        return redirect.<ApkDownload>map(ApkRedirect::new)
                .orElseGet(() -> new ApkStream(filename, release.size(), files.open(release.key())));
    }

    private long lockPublisher()
    {
        return jdbc.queryForObject("SELECT highest_version_code FROM suki_app_release_pointer WHERE id=1 FOR UPDATE", Long.class);
    }

    private Release requireRelease(String id)
    {
        return jdbc.query(SELECT + " WHERE r.id=?", RELEASE, id).stream().findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "没有找到该安装包"));
    }

    private static MessageDigest sha256()
    {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }

    private static String cleanNotes(String notes)
    {
        String result = notes == null ? "" : notes.strip();
        if (result.length() > 4000) throw error(HttpStatus.BAD_REQUEST, "更新说明最多 4000 字符");
        return result;
    }

    private static ApiException error(HttpStatus status, String message)
    {
        return new ApiException(status, ApiErrorCode.INVALID_REQUEST, message);
    }

    public record AdminRelease(String id, String packageName, long versionCode, String versionName, int minSdk,
                               long sizeBytes, String sha256, String notes, String status, LocalDateTime createdAt,
                               LocalDateTime publishedAt) {}

    public record PublicRelease(long versionCode, String versionName, String packageName, int minSdk,
                                long sizeBytes, String sha256, String notes, String downloadPath) {}

    public sealed interface ApkDownload permits ApkRedirect, ApkStream {}

    public record ApkRedirect(URI url) implements ApkDownload {}

    public record ApkStream(String filename, long sizeBytes, StorageResource resource) implements ApkDownload {}

    private record Release(String id, long versionCode, String versionName, int minSdk, long size, String sha256,
                           String key, String notes, String status, LocalDateTime createdAt,
                           LocalDateTime publishedAt)
    {
        AdminRelease admin()
        {
            return new AdminRelease(id, PACKAGE_NAME, versionCode, versionName, minSdk, size,
                    sha256, notes, status, createdAt, publishedAt);
        }

        PublicRelease manifest()
        {
            return new PublicRelease(versionCode, versionName, PACKAGE_NAME, minSdk, size,
                    sha256, notes, "/api/v1/app-updates/" + id + "/apk");
        }
    }
}
