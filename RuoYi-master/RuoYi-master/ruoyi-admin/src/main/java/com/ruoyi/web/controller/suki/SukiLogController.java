package com.ruoyi.web.controller.suki;

import com.ruoyi.common.annotation.Anonymous;
import com.ruoyi.web.controller.media.SukiVideoStorage;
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
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Anonymous
@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = SukiAppController.APP_TOKEN)
@Tag(name = "SukiLog 日记与视频")
public class SukiLogController
{
    private static final Pattern VIDEO_ID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private final SukiSessions sessions;
    private final SukiAccounts accounts;
    private final SukiLogs logs;
    private final SukiVideoStorage storage;

    SukiLogController(SukiSessions sessions, SukiAccounts accounts, SukiLogs logs, SukiVideoStorage storage)
    {
        this.sessions = sessions;
        this.accounts = accounts;
        this.logs = logs;
        this.storage = storage;
    }

    @Operation(summary = "上传自己的 SukiLog 视频",
            description = "以原始 MP4 二进制上传，最大 24 MiB。客户端生成小写 UUID，同一 UUID 重试时文件内容必须一致；上传成功后记录最近上传时间。",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = SukiVideoStorage.VIDEO_TYPE,
                            schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "200", description = "视频上传就绪，可将 ID 写入日记", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "上传 UUID 已关联另一份内容")
    @ApiResponse(responseCode = "411", description = "缺少 Content-Length")
    @ApiResponse(responseCode = "413", description = "超过文件大小限制")
    @ApiResponse(responseCode = "415", description = "媒体类型或文件头无效")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败，可沿用原 UUID 重试")
    @PutMapping(value = "/media/videos/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SukiLogs.MediaReceipt> upload(
            @Parameter(description = "本次上传的小写 UUID") @PathVariable String id,
            @Parameter(description = "可选的录像时长，单位毫秒") @RequestHeader(value = "X-Video-Duration-Ms", required = false) Integer durationMs,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletRequest request) throws IOException
    {
        var profile = requireCouple(authorization);
        validateVideoId(id);
        if (durationMs != null && durationMs < 0) throw badRequest("录像时长不能为负数");
        try (var upload = storage.stage(request.getContentType(), request.getContentLengthLong(), request.getInputStream()))
        {
            return privateResponse(logs.upload(profile.coupleId(), profile.userId(), id, durationMs, upload));
        }
    }

    @Operation(summary = "上传 SukiLog 视频首帧缩略图", description = "上传与视频 UUID 对应的 JPEG 首帧缩略图，最大 128 KiB。图片对象私有保存在 OSS，并记录对象键。")
    @ApiResponse(responseCode = "204", description = "缩略图已保存")
    @ApiResponse(responseCode = "409", description = "视频尚未上传完成")
    @ApiResponse(responseCode = "413", description = "缩略图超过 128 KiB")
    @PutMapping(value = "/media/videos/{id}/thumbnail", consumes = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<Void> uploadThumbnail(
            @Parameter(description = "已上传视频的小写 UUID") @PathVariable String id,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody byte[] image)
    {
        var profile = requireCouple(authorization);
        validateVideoId(id);
        logs.uploadThumbnail(profile.coupleId(), profile.userId(), id, image);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "下载可访问的 SukiLog 视频",
            description = "可下载自己的已上传视频及对方已发布到同一情侣空间的视频。响应体是 MP4 文件。")
    @ApiResponse(responseCode = "200", description = "MP4 附件", content = @Content(mediaType = SukiVideoStorage.VIDEO_TYPE,
            schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "视频不存在或无权读取")
    @ApiResponse(responseCode = "502", description = "OSS 请求失败")
    @GetMapping("/media/videos/{id}")
    public void download(
            @Parameter(description = "上传回执或日记详情中的视频 UUID") @PathVariable String id,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletResponse response) throws IOException
    {
        var profile = requireCouple(authorization);
        validateVideoId(id);
        storage.download(logs.readableKey(profile.coupleId(), profile.userId(), id), id, response);
    }

    @Operation(summary = "保存我当天的 SukiLog",
            description = "保存或更新自己的日期记录。视频应已上传完成，并属于当前账号和情侣空间。")
    @ApiResponse(responseCode = "200", description = "保存成功，返回自己的记录", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "未找到自己的视频")
    @ApiResponse(responseCode = "409", description = "视频尚未上传完成")
    @PutMapping(value = "/sukilog/days/{date}/me", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SukiLogs.Entry> save(
            @Parameter(description = "情侣空间日历日期", example = "2026-11-17") @PathVariable String date,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody SaveEntry request)
    {
        var profile = requireCouple(authorization);
        validateVideoId(request.mediaId());
        String note = request.note() == null ? "" : request.note();
        if (request.mood() == null || note.codePointCount(0, note.length()) > 500)
        {
            throw badRequest("请选择心情，文字不能超过 500 字");
        }
        return privateResponse(logs.save(profile.coupleId(), profile.userId(), dayDate(date), request.mood(), note, request.mediaId()));
    }

    @Operation(summary = "查询当天双方的 SukiLog",
            description = "返回当前情侣空间当天已发布的记录。双方记录均可用时，exportReady 为 true。")
    @ApiResponse(responseCode = "200", description = "当天记录，尚未发布时列表为空", useReturnTypeSchema = true)
    @GetMapping(value = "/sukilog/days/{date}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SukiLogs.Day> day(
            @Parameter(description = "情侣空间日历日期", example = "2026-11-17") @PathVariable String date,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        return privateResponse(logs.day(requireCouple(authorization).coupleId(), dayDate(date)));
    }

    @Operation(summary = "查询 SukiLog 月历",
            description = "按月份返回已发布记录的日期、作者和心情，供月历标记使用。")
    @ApiResponse(responseCode = "200", description = "月份的心情标记列表", useReturnTypeSchema = true)
    @GetMapping(value = "/sukilog/calendar", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<SukiLogs.CalendarEntry>> calendar(
            @Parameter(description = "情侣空间月份（YYYY-MM）", example = "2026-11") @RequestParam String month,
            @Parameter(hidden = true) @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        return privateResponse(logs.calendar(requireCouple(authorization).coupleId(), calendarMonth(month)));
    }

    private SukiAccounts.Profile requireCouple(String authorization)
    {
        var profile = accounts.profile(sessions.userId(authorization));
        if (profile.coupleId() == null)
        {
            throw new SukiApiException(HttpStatus.FORBIDDEN, "COUPLE_REQUIRED", "请先绑定情侣空间");
        }
        return profile;
    }

    private static void validateVideoId(String id)
    {
        if (id == null || !VIDEO_ID.matcher(id).matches()) throw badRequest("视频 ID 必须为小写 UUID");
    }

    private static LocalDate dayDate(String value)
    {
        try
        {
            if (value.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")) return LocalDate.parse(value);
        }
        catch (DateTimeParseException ignored) { }
        throw badRequest("日期格式应为 YYYY-MM-DD");
    }

    private static YearMonth calendarMonth(String value)
    {
        try
        {
            if (value.matches("[1-9][0-9]{3}-[0-9]{2}")) return YearMonth.parse(value);
        }
        catch (DateTimeParseException ignored) { }
        throw badRequest("月份格式应为 YYYY-MM");
    }

    private static SukiApiException badRequest(String message)
    {
        return new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    private static <T> ResponseEntity<T> privateResponse(T body)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record SaveEntry(@Schema(example = "Happy") SukiLogs.Mood mood,
            @Schema(description = "心情文字，最多 500 字", example = "今天一起出去走走") String note,
            @Schema(description = "自己已上传的视频 UUID") String mediaId) {}
}
