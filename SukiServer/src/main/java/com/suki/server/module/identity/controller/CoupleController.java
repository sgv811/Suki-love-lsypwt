package com.suki.server.module.identity.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.dto.request.InviteRequest;
import com.suki.server.module.identity.dto.response.InviteResponse;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.service.CoupleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 情侣空间邀请与绑定。
 */
@RestController
@RequestMapping(value = "/api/v1/couple", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
@Tag(name = "Suki App 登录与绑定", description = "App 账号、令牌与情侣空间绑定。")
public class CoupleController
{
    private final CoupleService coupleService;
    private final AuthFacade authFacade;

    @Operation(summary = "生成四位情侣邀请码",
            description = "可提交自定义四位数字字符串（如 0042），省略 code 则随机生成。有效期 10 分钟，新码生成后替换旧码。")
    @ApiResponse(responseCode = "200", description = "邀请码和有效时长")
    @ApiResponse(responseCode = "409", description = "邀请码被占用或账号已绑定")
    @PostMapping("/invites")
    public ResponseEntity<InviteResponse> createInvite(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) InviteRequest request)
    {
        long userId = authFacade.userId(authorization);
        return Responses.ok(coupleService.createInvite(userId, request == null ? null : request.code()));
    }

    @Operation(summary = "使用邀请码绑定情侣空间",
            description = "提交对方的四位邀请码。两位账号均未绑定时才可成功，成功后立即消耗邀请。")
    @ApiResponse(responseCode = "200", description = "绑定成功，返回已更新的账号状态")
    @ApiResponse(responseCode = "404", description = "邀请码无效或已过期")
    @ApiResponse(responseCode = "409", description = "使用了自己的邀请码或账号已绑定")
    @ApiResponse(responseCode = "429", description = "尝试次数过多")
    @PostMapping("/invites/accept")
    public ResponseEntity<ProfileResponse> acceptInvite(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody InviteRequest request)
    {
        long userId = authFacade.userId(authorization);
        return Responses.ok(coupleService.acceptInvite(userId, request.code()));
    }
}