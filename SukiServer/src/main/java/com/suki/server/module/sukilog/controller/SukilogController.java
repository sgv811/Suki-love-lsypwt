package com.suki.server.module.sukilog.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.common.util.Validators;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.sukilog.dto.request.SaveEntryRequest;
import com.suki.server.module.sukilog.dto.response.CalendarEntryResponse;
import com.suki.server.module.sukilog.dto.response.DayResponse;
import com.suki.server.module.sukilog.dto.response.EntryResponse;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.facade.CoupleContext;
import com.suki.server.module.sukilog.service.SukilogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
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

/**
 * SukiLog 日记与月历。
 */
@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
@Tag(name = "SukiLog 日记与视频", description = "每日心情、视频与月历。")
public class SukilogController
{
    private final SukilogService sukilogService;
    private final AuthFacade authFacade;

    @Operation(summary = "保存我当天的 SukiLog", description = "保存或更新自己的日期记录。视频应已上传完成，并属于当前账号和情侣空间。")
    @ApiResponse(responseCode = "200", description = "保存成功，返回自己的记录")
    @ApiResponse(responseCode = "404", description = "未找到自己的视频")
    @ApiResponse(responseCode = "409", description = "视频尚未上传完成")
    @PutMapping("/sukilog/days/{date}/me")
    public ResponseEntity<EntryResponse> save(
            @Parameter(description = "情侣空间日历日期", example = "2026-11-17") @PathVariable String date,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody SaveEntryRequest request)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        LocalDate day = Validators.date(date);
        return Responses.ok(sukilogService.save(context.coupleId(), context.userId(), day,
                request.mood(), request.note(), request.mediaId()));
    }

    @Operation(summary = "查询当天双方的 SukiLog", description = "返回当前情侣空间当天已发布的记录。双方记录均可用时，exportReady 为 true。")
    @ApiResponse(responseCode = "200", description = "当天记录，尚未发布时列表为空")
    @GetMapping("/sukilog/days/{date}")
    public ResponseEntity<DayResponse> day(
            @Parameter(description = "情侣空间日历日期", example = "2026-11-17") @PathVariable String date,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return Responses.ok(sukilogService.day(context.coupleId(), Validators.date(date)));
    }

    @Operation(summary = "查询 SukiLog 月历", description = "按月份返回已发布记录的日期、作者和心情，供月历标记使用。")
    @ApiResponse(responseCode = "200", description = "月份的心情标记列表")
    @GetMapping("/sukilog/calendar")
    public ResponseEntity<List<CalendarEntryResponse>> calendar(
            @Parameter(description = "情侣空间月份（YYYY-MM）", example = "2026-11") @RequestParam String month,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization)
    {
        CoupleContext context = authFacade.requireCouple(authorization);
        return Responses.ok(sukilogService.calendar(context.coupleId(), Validators.month(month)));
    }
}