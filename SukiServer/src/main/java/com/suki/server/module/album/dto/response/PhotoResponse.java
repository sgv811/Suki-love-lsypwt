package com.suki.server.module.album.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 相册照片信息。
 */
@Schema(description = "相册照片信息")
public record PhotoResponse(
        @Schema(description = "照片 UUID") String id,
        @Schema(description = "所属相册 UUID") String albumId,
        @Schema(description = "相册名称") String albumName,
        @Schema(description = "情侣空间 ID") long coupleId,
        @Schema(description = "上传者用户 ID") long uploaderId,
        @Schema(description = "上传者昵称") String uploaderName,
        @Schema(description = "上传者账号，普通接口省略") @JsonInclude(JsonInclude.Include.NON_NULL) String uploaderUsername,
        @Schema(description = "拍摄日期") LocalDate captureDate,
        @Schema(description = "上传时间（ISO-8601 UTC）") Instant uploadedAt,
        @Schema(description = "文件字节数") int sizeBytes)
{
}