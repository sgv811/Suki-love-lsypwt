package com.ruoyi.web.controller.media;

import com.ruoyi.common.annotation.Anonymous;
import com.ruoyi.web.controller.media.SukiVideoStorage.VideoError;
import static com.ruoyi.web.controller.media.SukiVideoStorage.VIDEO_TYPE;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Anonymous
@RestController
@RequestMapping("/api/media")
@Tag(name = "SukiLog 文件")
public class SukiMediaController
{
    private static final String OBJECT_PREFIX = "sukilog/videos/";
    private static final Pattern CLIP_ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final boolean tokenConfigured;
    private final byte[] authorization;
    private final SukiVideoStorage storage;

    public SukiMediaController(SukiVideoStorage storage, @Value("${suki.media.token:}") String token)
    {
        this.storage = storage;
        this.tokenConfigured = token.length() >= 24;
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
    }

    @Operation(summary = "检测文件服务",
            description = "ready 表示后端配置已加载。可带令牌验证 authorized，OSS 权限需要实际上传和下载验证。")
    @GetMapping("/status")
    public ResponseEntity<Status> status(
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Status("suki-media", ready(), ready() && authorized(token), SukiVideoStorage.MAX_BYTES));
    }

    @Operation(summary = "上传 MP4 到 OSS", description = "发送原始二进制 MP4，携带 Content-Length。上限 24 MiB。同一 UUID 对应同一个 OSS 对象键。",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = VIDEO_TYPE, schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "200", description = "上传成功", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "无效 UUID 或文件过短")
    @ApiResponse(responseCode = "401", description = "令牌错误")
    @ApiResponse(responseCode = "411", description = "缺少 Content-Length")
    @ApiResponse(responseCode = "413", description = "超过 24 MiB")
    @ApiResponse(responseCode = "415", description = "媒体类型或 MP4 文件头无效")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败")
    @ApiResponse(responseCode = "503", description = "文件服务尚未配置")
    @PutMapping(value = "/videos/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Receipt upload(@Parameter(description = "小写视频 UUID") @PathVariable String id,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            HttpServletRequest request) throws IOException
    {
        checkAccess(token);
        String key = objectKey(id);
        try (var upload = storage.stage(request.getContentType(), request.getContentLengthLong(), request.getInputStream()))
        {
            storage.put(key, upload);
            return new Receipt(id, upload.size(), VIDEO_TYPE);
        }
    }

    @Operation(summary = "按视频 ID 下载 MP4", description = "使用上传时返回的视频 UUID，凭文件访问令牌从 OSS 下载 MP4 附件。")
    @ApiResponse(responseCode = "200", description = "MP4 附件",
            content = @Content(mediaType = VIDEO_TYPE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "无效 UUID")
    @ApiResponse(responseCode = "401", description = "令牌错误")
    @ApiResponse(responseCode = "404", description = "视频不存在")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败")
    @ApiResponse(responseCode = "503", description = "文件服务尚未配置")
    @GetMapping("/videos/{id}")
    public void download(@Parameter(description = "上传回执中的小写视频 UUID") @PathVariable String id,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            HttpServletResponse response) throws IOException
    {
        checkAccess(token);
        storage.download(objectKey(id), id, response);
    }

    @ExceptionHandler(VideoError.class)
    public ResponseEntity<ApiError> mediaError(VideoError error)
    {
        return ResponseEntity.status(error.status()).body(new ApiError(error.getMessage()));
    }

    private boolean ready()
    {
        return tokenConfigured && storage.ready();
    }

    private boolean authorized(String token)
    {
        return token != null && MessageDigest.isEqual(authorization, token.getBytes(StandardCharsets.UTF_8));
    }

    private void checkAccess(String token)
    {
        if (!ready()) throw new VideoError(HttpStatus.SERVICE_UNAVAILABLE, "文件服务尚未配置");
        if (!authorized(token)) throw new VideoError(HttpStatus.UNAUTHORIZED, "文件访问令牌有误");
    }

    private static String objectKey(String id)
    {
        if (!CLIP_ID.matcher(id).matches())
        {
            throw new VideoError(HttpStatus.BAD_REQUEST, "视频 ID 必须为小写 UUID");
        }
        return OBJECT_PREFIX + id.substring(0, 2) + "/" + id + ".mp4";
    }

    private record Status(String service, boolean ready, boolean authorized, long maxBytes) {}
    private record Receipt(String id, long size, String contentType) {}
    private record ApiError(String message) {}

}
