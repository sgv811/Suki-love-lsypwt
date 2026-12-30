package com.suki.server.module.updates.controller;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.controller.AdminWebConfig;
import com.suki.server.module.updates.service.impl.AppUpdateService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class AppUpdateController
{
    private final AppUpdateService updates;

    @GetMapping("/api/admin/app-updates")
    public ResponseEntity<List<AppUpdateService.AdminRelease>> list()
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(updates.list());
    }

    @PostMapping("/api/admin/app-updates/direct-upload")
    public ResponseEntity<AppUpdateService.DirectUpload> beginDirectUpload(@RequestBody DirectUploadRequest request,
            @RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId)
    {
        int minSdk = request.minSdk() == null ? 26 : request.minSdk();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(updates.beginDirectUpload(request.filename(), request.sizeBytes(), request.versionName(),
                        request.versionCode(), minSdk, request.notes(), userId));
    }

    @PostMapping("/api/admin/app-updates/direct-upload/{id}/complete")
    public ResponseEntity<AppUpdateService.AdminRelease> finishDirectUpload(@PathVariable String id,
            @RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId) throws IOException
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(updates.finishDirectUpload(id, userId));
    }

    @GetMapping("/api/admin/app-updates/upload-progress/{id}")
    public ResponseEntity<AppUpdateService.UploadProgress> uploadProgress(@PathVariable String id,
            @RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId)
    {
        var progress = updates.uploadProgress(id, userId);
        return progress == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
                : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(progress);
    }

    @PostMapping(value = "/api/admin/app-updates", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AppUpdateService.AdminRelease> upload(@RequestParam MultipartFile apk,
            @RequestParam String versionName, @RequestParam int versionCode,
            @RequestParam(defaultValue = "26") int minSdk,
            @RequestParam(defaultValue = "") String notes,
            @RequestParam(required = false) String uploadId,
            @RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId) throws IOException
    {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(updates.upload(apk, versionName, versionCode, minSdk, notes, userId, uploadId));
    }

    @PostMapping("/api/admin/app-updates/{id}/notes")
    public AppUpdateService.AdminRelease saveNotes(@PathVariable String id, @RequestBody ReleaseNotes request)
    {
        return updates.saveNotes(id, request.notes());
    }

    @PostMapping("/api/admin/app-updates/{id}/publish")
    public AppUpdateService.AdminRelease publish(@PathVariable String id)
    {
        return updates.publish(id);
    }

    @PostMapping("/api/admin/app-updates/{id}/withdraw")
    public AppUpdateService.AdminRelease withdraw(@PathVariable String id)
    {
        return updates.withdraw(id);
    }

    @GetMapping("/api/v1/app-updates/latest")
    public ResponseEntity<AppUpdateService.PublicRelease> latest()
    {
        var release = updates.latest();
        return release == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
                : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(release);
    }

    @GetMapping("/api/v1/app-updates/{id}/apk")
    public void download(@PathVariable String id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            HttpServletResponse response) throws IOException
    {
        var result = updates.openDownload(id);
        if (result instanceof AppUpdateService.ApkRedirect redirect)
        {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.LOCATION, redirect.url().toASCIIString());
            response.setStatus(HttpStatus.FOUND.value());
            return;
        }
        var download = (AppUpdateService.ApkStream) result;
        try (var resource = download.resource())
        {
            if (resource.contentLength() != download.sizeBytes())
            {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.INVALID_REQUEST, "存储中的安装包与发布记录大小不一致");
            }
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(download.filename()).build().toString());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentType("application/vnd.android.package-archive");
            long size = download.sizeBytes();
            response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
            if (rangeHeader == null)
            {
                response.setContentLengthLong(size);
                resource.stream().transferTo(response.getOutputStream());
                return;
            }
            long start;
            long end;
            try
            {
                var ranges = HttpRange.parseRanges(rangeHeader);
                if (ranges.size() != 1) throw new IllegalArgumentException("Expected one byte range");
                start = ranges.get(0).getRangeStart(size);
                end = ranges.get(0).getRangeEnd(size);
                if (start < 0 || start > end || end >= size) throw new IllegalArgumentException("Invalid byte range");
            }
            catch (IllegalArgumentException invalid)
            {
                response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
                response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + size);
                return;
            }
            var stream = resource.stream();
            stream.skipNBytes(start);
            long remaining = end - start + 1;
            response.setStatus(HttpStatus.PARTIAL_CONTENT.value());
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + size);
            response.setContentLengthLong(remaining);
            var output = response.getOutputStream();
            byte[] buffer = new byte[64 * 1024];
            while (remaining > 0)
            {
                int count = stream.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (count < 0) throw new IOException("Unexpected end of APK stream");
                output.write(buffer, 0, count);
                remaining -= count;
            }
        }
    }

    public record ReleaseNotes(String notes) {}

    public record DirectUploadRequest(String filename, long sizeBytes, String versionName, int versionCode,
                                      Integer minSdk, String notes) {}
}
