package com.suki.server.module.identity.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.common.exception.ApiException;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.service.impl.CoupleBackgroundService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequestMapping("/api/v1/couple/backgrounds")
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
public class CoupleBackgroundController
{
    private final AuthFacade auth;
    private final CoupleBackgroundService backgrounds;

    @GetMapping
    public ResponseEntity<CoupleBackgroundService.Manifest> manifest(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @RequestParam long coupleId, WebRequest request)
    {
        var manifest = backgrounds.manifest(requireSpace(token, coupleId));
        var cache = CacheControl.noCache().cachePrivate();
        if (request.checkNotModified(manifest.etag()))
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(cache)
                    .varyBy(HttpHeaders.AUTHORIZATION).eTag(manifest.etag()).build();
        return ResponseEntity.ok().cacheControl(cache).varyBy(HttpHeaders.AUTHORIZATION).eTag(manifest.etag()).body(manifest);
    }

    @GetMapping(value = "/{target}/image", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> image(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @PathVariable String target, @RequestParam long coupleId, @RequestParam long revision)
    {
        byte[] bytes = backgrounds.image(requireSpace(token, coupleId), target, revision);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentLength(bytes.length)
                .contentType(MediaType.IMAGE_JPEG).body(bytes);
    }

    @PutMapping(value = "/{target}", consumes = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<CoupleBackgroundService.Revision> replace(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @PathVariable String target, @RequestParam long coupleId, @RequestParam long revision,
            HttpServletRequest request) throws IOException
    {
        long owner = requireSpace(token, coupleId);
        int limit = CoupleBackgroundService.MAX_BYTES;
        if (request.getContentLengthLong() > limit)
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "BACKGROUND_TOO_LARGE", "背景图片不能超过 2 MiB");
        byte[] bytes = request.getInputStream().readNBytes(limit + 1);
        return Responses.ok(backgrounds.save(owner, target, revision, bytes));
    }

    @DeleteMapping("/{target}")
    public ResponseEntity<CoupleBackgroundService.Revision> restoreDefault(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @PathVariable String target, @RequestParam long coupleId, @RequestParam long revision)
    {
        return Responses.ok(backgrounds.save(requireSpace(token, coupleId), target, revision, null));
    }

    private long requireSpace(String token, long expectedCouple)
    {
        long coupleId = auth.requireCouple(token).coupleId();
        if (coupleId != expectedCouple)
            throw new ApiException(HttpStatus.CONFLICT, "BACKGROUND_COUPLE_CHANGED", "情侣空间已切换，请刷新后重试");
        return coupleId;
    }
}
