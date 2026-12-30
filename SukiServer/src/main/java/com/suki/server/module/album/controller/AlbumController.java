package com.suki.server.module.album.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.framework.storage.StorageResource;
import com.suki.server.module.album.dto.request.AlbumNameRequest;
import com.suki.server.module.album.dto.response.AlbumListResponse;
import com.suki.server.module.album.dto.response.AlbumResponse;
import com.suki.server.module.album.dto.response.PhotoPageResponse;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.album.service.AlbumService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 情侣空间共享相册。
 */
@RestController
@RequestMapping(value = "/api/v1/albums", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
@Tag(name = "恋爱相册", description = "情侣空间共享相册与照片。")
public class AlbumController
{
    private final AlbumService albumService;
    private final AuthFacade authFacade;

    @Operation(summary = "查看共享相册", description = "返回当前情侣空间的相册列表、照片用量和总容量。")
    @GetMapping
    public AlbumListResponse list(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return albumService.list(context.coupleId());
    }

    @Operation(summary = "新建共享相册", description = "在当前情侣空间内创建相册，JSON 请求体包含 name。")
    @PostMapping
    public AlbumResponse create(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody AlbumNameRequest request)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return albumService.create(context.coupleId(), request.name());
    }

    @Operation(summary = "修改相册名称", description = "修改当前情侣空间内的相册名称，JSON 请求体包含 name。")
    @PutMapping("/{albumId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rename(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String albumId, @RequestBody AlbumNameRequest request)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        albumService.rename(context.coupleId(), albumId, request.name());
    }

    @Operation(summary = "查看相册照片", description = "按拍摄日期、上传时间和照片 ID 倒序分页，每页最多 100 张。")
    @GetMapping("/{albumId}/photos")
    public PhotoPageResponse photos(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String albumId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "60") int size)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return albumService.photos(context.coupleId(), albumId, page, size);
    }

    @Operation(summary = "上传一张相册照片",
            description = "photoId 为客户端生成的小写 UUID，captureDate 为 YYYY-MM-DD。使用同一 UUID 和 JPEG 内容重试，空间容量为 1000 张，单张最大 10 MB。",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.IMAGE_JPEG_VALUE,
                            schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "204", description = "照片已可见")
    @ApiResponse(responseCode = "409", description = "空间已满、上传 UUID 已被占用、同一照片正在上传或本次上传已过期")
    @ApiResponse(responseCode = "413", description = "照片超过大小上限")
    @ApiResponse(responseCode = "502", description = "OSS 暂不可用，可使用同一 UUID 重试")
    @PutMapping(value = "/{albumId}/photos/{photoId}", consumes = MediaType.IMAGE_JPEG_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void upload(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String albumId, @PathVariable String photoId,
            @Parameter(description = "拍摄日期", example = "2026-11-17")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate captureDate,
            HttpServletRequest request) throws IOException
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        albumService.upload(context.coupleId(), context.userId(), albumId, photoId, captureDate,
                request.getContentLengthLong(), request.getInputStream());
    }

    @Operation(summary = "查看相册原图或缩略图",
            description = "只允许当前情侣空间成员读取。thumbnail=true 优先读取已保存的 JPEG 缩略图，缺失时由 OSS 即时缩放。false 读取完整 JPEG。")
    @ApiResponse(responseCode = "200", description = "JPEG 照片",
            content = @Content(mediaType = MediaType.IMAGE_JPEG_VALUE,
                    schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "照片不存在或无访问权限")
    @GetMapping(value = "/{albumId}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    public void read(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String albumId, @PathVariable String photoId,
            @RequestParam(defaultValue = "false") boolean thumbnail,
            HttpServletResponse response) throws IOException
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        try (StorageResource resource = albumService.openPhoto(context.coupleId(), albumId, photoId, thumbnail))
        {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentType(MediaType.IMAGE_JPEG_VALUE);
            if (resource.contentLength() > 0)
            {
                response.setContentLengthLong(resource.contentLength());
            }
            resource.stream().transferTo(response.getOutputStream());
        }
    }

    @Operation(summary = "删除共享相册照片", description = "当前空间成员可以删除照片。照片立即从相册隐藏，OSS 删除失败时自动重试。")
    @DeleteMapping("/{albumId}/photos/{photoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String albumId, @PathVariable String photoId)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        albumService.delete(context.coupleId(), albumId, photoId);
    }
}
