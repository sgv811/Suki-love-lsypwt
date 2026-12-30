package com.suki.server.module.sukilog.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.framework.storage.StorageResource;
import com.suki.server.module.sukilog.domain.MediaTypes;
import com.suki.server.module.sukilog.dto.response.MediaReceiptResponse;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.sukilog.service.MediaService;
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
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SukiLog 视频上传与下载。
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
@Tag(name = "SukiLog 日记与视频", description = "每日心情、视频与月历。")
public class MediaController
{
    private final MediaService mediaService;
    private final AuthFacade authFacade;
    private final MediaProperties mediaProperties;

    @Operation(summary = "上传自己的 SukiLog 视频",
            description = "以原始 MP4 二进制上传，最大 24 MiB。客户端生成小写 UUID，同一 UUID 重试时文件内容必须一致。",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "video/mp4", schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "200", description = "视频上传就绪，可将 ID 写入日记")
    @ApiResponse(responseCode = "409", description = "上传 UUID 已关联另一份内容")
    @ApiResponse(responseCode = "411", description = "缺少 Content-Length")
    @ApiResponse(responseCode = "413", description = "超过文件大小限制")
    @ApiResponse(responseCode = "415", description = "媒体类型或文件头无效")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败，可沿用原 UUID 重试")
    @PutMapping(value = "/media/videos/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MediaReceiptResponse> upload(
            @Parameter(description = "本次上传的小写 UUID") @PathVariable String id,
            @Parameter(description = "可选的录像时长，单位毫秒")
            @RequestHeader(value = "X-Video-Duration-Ms", required = false) Integer durationMs,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletRequest request) throws IOException
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return Responses.ok(mediaService.uploadVideo(context.coupleId(), context.userId(), id, durationMs,
                request.getContentType(), request.getContentLengthLong(), request.getInputStream()));
    }

    @Operation(summary = "上传 SukiLog 视频首帧缩略图",
            description = "上传与视频 UUID 对应的 JPEG 首帧缩略图，最大 128 KiB。",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.IMAGE_JPEG_VALUE,
                            schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "204", description = "缩略图已保存")
    @ApiResponse(responseCode = "409", description = "视频尚未上传完成")
    @PutMapping(value = "/media/videos/{id}/thumbnail", consumes = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<Void> uploadThumbnail(
            @Parameter(description = "已上传视频的小写 UUID") @PathVariable String id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletRequest request) throws IOException
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        byte[] image = request.getInputStream()
                .readNBytes((int) mediaProperties.getVideoThumbnailMaxBytes() + 1);
        mediaService.uploadVideoThumbnail(context.coupleId(), context.userId(), id, image);
        return Responses.noContent();
    }

    @Operation(summary = "下载可访问的 SukiLog 视频",
            description = "可下载自己的已上传视频及对方已发布到同一情侣空间的视频。响应体是 MP4 文件。")
    @ApiResponse(responseCode = "200", description = "MP4 附件",
            content = @Content(mediaType = "video/mp4", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "视频不存在或无权读取")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败")
    @GetMapping("/media/videos/{id}")
    public void download(
            @Parameter(description = "上传回执或日记详情中的视频 UUID") @PathVariable String id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletResponse response) throws IOException
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        try (StorageResource resource = mediaService.openVideo(context.coupleId(), context.userId(), id))
        {
            response.setContentType(MediaTypes.VIDEO_MP4);
            if (resource.contentLength() >= 0)
            {
                response.setContentLengthLong(resource.contentLength());
            }
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + ".mp4\"");
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            resource.stream().transferTo(response.getOutputStream());
        }
    }
}