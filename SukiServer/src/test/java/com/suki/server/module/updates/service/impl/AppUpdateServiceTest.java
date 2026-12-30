package com.suki.server.module.updates.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.suki.server.common.exception.ApiException;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.framework.storage.FileStorage;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.StorageResource;
import com.suki.server.framework.storage.oss.OssFileStorage;
import com.suki.server.module.updates.controller.AppUpdateController;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpServletResponse;

class AppUpdateServiceTest
{
    private final FileStorage files = mock(FileStorage.class);
    private final SignedObjectStorage signed = mock(SignedObjectStorage.class);
    private AppUpdateService updates;

    @BeforeEach
    void setUp() throws Exception
    {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        String fullSchema = Files.readString(Path.of("sql/suki_v2_full_init.sql"));
        String schema = fullSchema.substring(fullSchema.indexOf("-- Version 7:"), fullSchema.indexOf("-- 兼容旧库升级"));
        new ResourceDatabasePopulator(new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8))).execute(dataSource);
        updates = new AppUpdateService(new JdbcTemplate(dataSource), files, signed);
        when(signed.inspect(anyString())).thenReturn(new SignedObjectStorage.ObjectInfo(3, "application/vnd.android.package-archive", "etag", null, null));
    }

    @Test
    void onlyCurrentPublishedApkCanBeDownloaded() throws Exception
    {
        var draft = upload(11);
        assertEquals("DRAFT", draft.status());
        assertNull(updates.latest());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ApiException.class, () -> updates.openDownload(draft.id())).status());
        verify(files, never()).open(anyString());

        updates.saveNotes(draft.id(), "");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class, () -> updates.publish(draft.id())).status());
        updates.saveNotes(draft.id(), "本次更新说明");

        assertEquals("PUBLISHED", updates.publish(draft.id()).status());
        assertEquals(11, updates.latest().versionCode());
        assertEquals("0.2.4", updates.latest().versionName());
        assertEquals(26, updates.latest().minSdk());
        assertEquals("本次更新说明", updates.latest().notes());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ApiException.class, () -> updates.saveNotes(draft.id(), "其他说明")).status());
        var bytes = new byte[] {1, 2, 3};
        when(files.open("app-updates/" + draft.id() + ".apk")).thenAnswer(ignored ->
                new StorageResource(new ByteArrayInputStream(bytes), bytes.length, "application/vnd.android.package-archive"));
        var response = new MockHttpServletResponse();
        var controller = new AppUpdateController(updates);
        controller.download(draft.id(), null, response);
        assertEquals(200, response.getStatus());
        assertEquals("attachment; filename=\"suki-11.apk\"", response.getHeader("Content-Disposition"));
        assertEquals(3, response.getContentLength());
        assertArrayEquals(bytes, response.getContentAsByteArray());
        var resumed = new MockHttpServletResponse();
        controller.download(draft.id(), "bytes=1-", resumed);
        assertEquals(206, resumed.getStatus());
        assertEquals("bytes 1-2/3", resumed.getHeader("Content-Range"));
        assertArrayEquals(new byte[] {2, 3}, resumed.getContentAsByteArray());
        var invalid = new MockHttpServletResponse();
        controller.download(draft.id(), "bytes=3-", invalid);
        assertEquals(416, invalid.getStatus());
        assertEquals("bytes */3", invalid.getHeader("Content-Range"));
        assertEquals("WITHDRAWN", updates.withdraw(draft.id()).status());
        assertNull(updates.latest());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ApiException.class, () -> updates.openDownload(draft.id())).status());
        verify(files, times(3)).open(anyString());
    }

    @Test
    void withdrawnAndHistoricalApksCanBePublishedAgainAfterUploadingTheSameVersion() throws Exception
    {
        var original = upload(11);
        var firstPublication = updates.publish(original.id()).publishedAt();
        updates.withdraw(original.id());

        var replacement = updates.upload(new MockMultipartFile("apk", "suki.apk", null, new byte[]{4, 5, 6}),
                original.versionName(), 11, 26, "替换安装包", 17);
        assertNotEquals(original.id(), replacement.id());
        assertNotEquals(original.sha256(), replacement.sha256());
        assertEquals("DRAFT", replacement.status());
        assertNull(updates.latest());

        updates.publish(replacement.id());
        assertEquals(replacement.sha256(), updates.latest().sha256());
        var newer = upload(12);
        updates.publish(newer.id());
        assertEquals("PUBLISHED", updates.publish(replacement.id()).status());
        assertEquals(replacement.sha256(), updates.latest().sha256());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> updates.openDownload(newer.id())).status());

        assertEquals(firstPublication, updates.publish(original.id()).publishedAt());
        assertEquals(original.sha256(), updates.latest().sha256());
        updates.publish(replacement.id());
        assertEquals("SUPERSEDED", updates.list().stream().filter(row -> row.id().equals(original.id())).findFirst().orElseThrow().status());
        assertEquals(3, updates.list().size());
    }

    @Test
    void downloadRedirectsOnlyWhileReleaseIsPublished() throws Exception
    {
        var draft = upload(11);
        var controller = new AppUpdateController(updates);
        assertThrows(ApiException.class, () -> controller.download(draft.id(), null, new MockHttpServletResponse()));
        verify(signed, never()).signApkDownload(anyString(), anyString());

        updates.publish(draft.id());
        var url = URI.create("https://apk.example.com/app-updates/" + draft.id() + ".apk?signature=signed%2Bvalue");
        when(signed.signApkDownload("app-updates/" + draft.id() + ".apk", "suki-11.apk")).thenReturn(Optional.of(url));
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.download(draft.id(), "bytes=1-", response);
        assertEquals(302, response.getStatus());
        assertEquals(url.toASCIIString(), response.getHeader("Location"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals(0, response.getContentAsByteArray().length);
        verify(files, never()).open(anyString());

        updates.withdraw(draft.id());
        assertThrows(ApiException.class, () -> controller.download(draft.id(), null, new MockHttpServletResponse()));
        verify(signed, times(1)).signApkDownload(anyString(), anyString());
    }

    @Test
    void directUploadCanOnlyBeConfirmedByItsOwnerAndHashesThePrivateCopy() throws Exception
    {
        var existing = upload(11);
        String type = "application/vnd.android.package-archive";
        when(signed.signApkUpload(startsWith("app-updates/staging/"), eq(3L))).thenReturn(
                new SignedObjectStorage.UploadLink("https://apk.example.com/staging", Map.of("Content-Type", type),
                        Instant.now().plusSeconds(600).getEpochSecond()));
        var controller = new AppUpdateController(updates);
        var request = new AppUpdateController.DirectUploadRequest("suki.apk", 3L, "0.2.4", 11, null, "更新说明");
        var upload = controller.beginDirectUpload(request, 17).getBody();
        assertNotNull(upload);
        assertEquals(java.util.List.of(existing), updates.list());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> controller.finishDirectUpload(upload.id(), 18)).status());

        String staging = "app-updates/staging/" + upload.id() + ".bin";
        String finalKey = "app-updates/" + upload.id() + ".apk";
        when(signed.inspect(staging)).thenReturn(new SignedObjectStorage.ObjectInfo(2, type, "other", null, null));
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ApiException.class, () -> controller.finishDirectUpload(upload.id(), 17)).status());
        verify(signed, never()).promote(anyString(), anyString(), any());

        var object = new SignedObjectStorage.ObjectInfo(3, type, "etag", null, null);
        when(signed.inspect(staging)).thenReturn(object);
        when(files.open(finalKey)).thenReturn(new StorageResource(new ByteArrayInputStream(new byte[]{1, 2, 3}), 3, type));
        var draft = controller.finishDirectUpload(upload.id(), 17).getBody();
        assertNotNull(draft);
        assertEquals("DRAFT", draft.status());
        assertEquals(26, draft.minSdk());
        assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81", draft.sha256());
        assertEquals(draft, controller.finishDirectUpload(upload.id(), 17).getBody());
        assertNull(updates.latest());
        assertEquals("PUBLISHED", updates.publish(draft.id()).status());
        verify(signed).promote(staging, finalKey, object);
        verify(files).delete(staging);
        verify(files, times(1)).put(anyString(), any(Path.class), anyLong(), anyString());
    }

    @Test
    void ossSdkSignsTheConfiguredCustomHostAndPreservesTheApkKey()
    {
        var config = new MediaProperties();
        config.setBucket("test-bucket");
        config.setRegion("cn-beijing");
        config.setEndpoint("https://oss-cn-beijing.aliyuncs.com");
        config.setAccessKeyId("test-access-key");
        config.setAccessKeySecret("test-secret");
        config.setApkDownloadEndpoint("https://apk.example.com");
        var storage = new OssFileStorage(config);
        try
        {
            URI url = storage.signApkDownload("app-updates/test.apk", "suki-11.apk").orElseThrow();
            assertEquals("https", url.getScheme());
            assertEquals("apk.example.com", url.getHost());
            assertEquals("/app-updates/test.apk", url.getPath());
            assertTrue(url.getQuery().contains("x-oss-expires=300") || url.getQuery().contains("x-oss-expires=299"));
            assertTrue(url.getQuery().contains("x-oss-signature="));
            assertTrue(url.getQuery().contains("response-content-disposition=attachment; filename=\"suki-11.apk\""));
            assertFalse(url.getQuery().contains("response-content-type="));
            var put = storage.signApkUpload("app-updates/staging/test.bin", 3);
            assertEquals("apk.example.com", URI.create(put.url()).getHost());
            assertEquals("/app-updates/staging/test.bin", URI.create(put.url()).getPath());
            assertTrue(URI.create(put.url()).getQuery().contains("x-oss-additional-headers=content-length"));
            assertEquals(Map.of("Content-Type", "application/vnd.android.package-archive"), put.headers());
        }
        finally
        {
            storage.close();
        }
        config.setApkDownloadEndpoint("https://test-bucket.oss-cn-beijing.aliyuncs.com");
        assertThrows(IllegalArgumentException.class, () -> new OssFileStorage(config));
    }

    @Test
    void uploadPreservesFileBytesAndUsesDeclaredMetadata() throws Exception
    {
        byte[] bytes = {1, 2, 3};
        doAnswer(invocation -> {
            Path stored = invocation.getArgument(1);
            assertArrayEquals(bytes, Files.readAllBytes(stored));
            return null;
        }).when(files).put(anyString(), any(Path.class), eq(3L), eq("application/vnd.android.package-archive"));
        var draft = updates.upload(new MockMultipartFile("apk", "suki.apk", null, bytes), "0.2.4", 11, 28, "更新说明", 17);
        assertEquals(28, draft.minSdk());
        assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81", draft.sha256());
    }

    @Test
    void invalidDeclaredMinSdkIsRejectedBeforeStorage()
    {
        var apk = new MockMultipartFile("apk", "suki.apk", null, new byte[] {1, 2, 3});
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> updates.upload(apk, "0.2.4", 11, 0, "更新说明", 17)).status());
        verifyNoInteractions(files);
    }

    @Test
    void apkUploadReportsRealStorageProgressOnlyToTheUploader() throws Exception
    {
        String id = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            LongConsumer progress = invocation.getArgument(4);
            assertEquals(new AppUpdateService.UploadProgress("OSS", 0, 3), updates.uploadProgress(id, 17));
            progress.accept(2L);
            assertEquals(new AppUpdateService.UploadProgress("OSS", 2, 3), updates.uploadProgress(id, 17));
            assertNull(updates.uploadProgress(id, 18));
            progress.accept(3L);
            return null;
        }).when(files).put(anyString(), any(Path.class), eq(3L), eq("application/vnd.android.package-archive"),
                any(LongConsumer.class));
        var apk = new MockMultipartFile("apk", "suki.apk", null, new byte[] {1, 2, 3});
        assertEquals("DRAFT", updates.upload(apk, "0.2.4", 11, 26, "", 17, id).status());
        assertNull(updates.uploadProgress(id, 17));
    }

    private AppUpdateService.AdminRelease upload(int versionCode) throws Exception
    {
        return updates.upload(new MockMultipartFile("apk", "suki.apk", null, new byte[] {1, 2, 3}),
                " 0.2.4 ", versionCode, 26, "更新说明", 17);
    }
}
