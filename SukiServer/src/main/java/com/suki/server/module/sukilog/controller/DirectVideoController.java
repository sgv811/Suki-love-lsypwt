package com.suki.server.module.sukilog.controller;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.util.Validators;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.framework.storage.SignedObjectStorage.ReadLink;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.sukilog.dto.response.MediaReceiptResponse;
import com.suki.server.module.sukilog.service.MediaService;
import com.suki.server.module.sukilog.service.impl.DirectVideoService;
import com.suki.server.module.sukilog.service.impl.DirectVideoService.UploadGrant;
import com.suki.server.module.sukilog.service.impl.DirectVideoService.UploadRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/media/videos/{id}")
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
public class DirectVideoController
{
    private final AuthFacade auth;
    private final DirectVideoService uploads;
    private final MediaService media;

    @PostMapping("/uploads/{kind}")
    public ResponseEntity<UploadGrant> prepare(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String id, @PathVariable String kind, @RequestBody UploadRequest request)
    {
        CoupleContext context = auth.requireCouple(authorization);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(uploads.prepare(context.coupleId(), context.userId(), id, thumbnail(kind), request));
    }

    @PostMapping("/uploads/{kind}/confirm")
    public ResponseEntity<MediaReceiptResponse> confirm(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String id, @PathVariable String kind, @RequestBody ConfirmRequest request) throws IOException
    {
        CoupleContext context = auth.requireCouple(authorization);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(uploads.confirm(context.coupleId(), context.userId(), id, thumbnail(kind), request.uploadId()));
    }

    @GetMapping("/download-url")
    public ResponseEntity<ReadLink> downloadUrl(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String id)
    {
        CoupleContext context = auth.requireCouple(authorization);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(media.videoLink(context.coupleId(), context.userId(), id));
    }

    @GetMapping("/thumbnail-url")
    public ResponseEntity<ReadLink> thumbnailUrl(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String id)
    {
        CoupleContext context = auth.requireCouple(authorization);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(media.thumbnailLink(context.coupleId(), context.userId(), id));
    }

    private static boolean thumbnail(String kind)
    {
        return switch (kind)
        {
            case "video" -> false;
            case "thumbnail" -> true;
            default -> throw Validators.badRequest(ApiErrorCode.INVALID_REQUEST, "无效的上传类型");
        };
    }

    public record ConfirmRequest(String uploadId) {}
}
