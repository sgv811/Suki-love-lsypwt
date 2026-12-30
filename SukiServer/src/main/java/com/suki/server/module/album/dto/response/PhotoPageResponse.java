package com.suki.server.module.album.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 相册照片分页。
 */
@Schema(description = "相册照片分页")
public record PhotoPageResponse(
        @Schema(description = "当前页照片") List<PhotoResponse> rows,
        @Schema(description = "照片总数") long total,
        @Schema(description = "当前页码") int page,
        @Schema(description = "每页数量") int size)
{
}