package com.suki.server.module.admin.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.module.identity.controller.AdminWebConfig;
import com.suki.server.module.identity.service.impl.UserAvatarService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/avatars")
@RequiredArgsConstructor
public class AdminAvatarController
{
    private final UserAvatarService avatars;

    @GetMapping("/me")
    public ResponseEntity<Thumbnail> me(@RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long userId)
    {
        return Responses.ok(new Thumbnail(avatars.adminThumbnails(List.of(userId)).get(userId)));
    }

    @PostMapping("/thumbnails")
    public ResponseEntity<Map<Long, String>> thumbnails(@RequestBody List<String> userIds)
    {
        if (userIds == null || userIds.size() > 50) throw invalidIds();
        try
        {
            var ids = userIds.stream().map(Long::parseLong).distinct().toList();
            if (ids.stream().anyMatch(id -> id <= 0)) throw invalidIds();
            return Responses.ok(avatars.adminThumbnails(ids));
        }
        catch (NumberFormatException failure)
        {
            throw invalidIds();
        }
    }

    private static ApiException invalidIds()
    {
        return Validators.badRequest(ApiErrorCode.INVALID_REQUEST, "无效的头像查询");
    }

    public record Thumbnail(String url) {}
}
