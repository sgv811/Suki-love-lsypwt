package com.suki.server.module.identity.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.common.exception.ApiException;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.facade.AuthContext;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.identity.service.impl.UserAvatarService;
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

@RestController
@RequestMapping("/api/v1/avatars")
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
public class UserAvatarController
{
    private final AuthFacade auth;
    private final UserAvatarService avatars;

    @GetMapping
    public ResponseEntity<UserAvatarService.Directory> directory(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token, @RequestParam long viewer)
    {
        return Responses.ok(avatars.directory(requireViewer(token, viewer)));
    }

    @GetMapping(value = "/{userId}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> image(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @PathVariable long userId, @RequestParam long viewer, @RequestParam long revision,
            @RequestParam(defaultValue = "true") boolean thumbnail)
    {
        var context = requireViewer(token, viewer);
        byte[] bytes = avatars.image(context.userId(), userId, revision, thumbnail);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .contentLength(bytes.length).body(bytes);
    }

    @PutMapping(value = "/me", consumes = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<UserAvatarService.Version> replace(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @RequestParam long viewer, HttpServletRequest request) throws IOException
    {
        var context = requireViewer(token, viewer);
        byte[] bytes = request.getInputStream().readNBytes(UserAvatarService.MAX_UPLOAD_BYTES + 1);
        return Responses.ok(avatars.save(context.userId(), bytes));
    }

    private AuthContext requireViewer(String token, long viewer)
    {
        var context = auth.requireUser(token);
        if (context.userId() != viewer)
            throw new ApiException(HttpStatus.FORBIDDEN, "AVATAR_ACCOUNT_CHANGED", "账号已切换，请重新打开头像设置");
        return context;
    }
}
