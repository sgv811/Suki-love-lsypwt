package com.suki.server.module.points.controller;

import com.suki.server.common.api.Responses;
import com.suki.server.module.identity.controller.AdminWebConfig;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.points.service.impl.PointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PointsController
{
    private final AuthFacade auth;
    private final PointsService points;

    @GetMapping("/api/v1/points")
    public ResponseEntity<PointsService.Page> mine(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @RequestParam(required = false) Long before)
    {
        return Responses.ok(points.page(auth.requireUser(token).userId(), before));
    }

    @PostMapping("/api/admin/users/{userId}/points/grants")
    public ResponseEntity<PointsService.Balance> grant(@PathVariable long userId,
            @RequestAttribute(AdminWebConfig.ADMIN_USER_ID) long adminId, @RequestBody GrantRequest request)
    {
        return Responses.ok(points.grant(userId, adminId, request.amount(), request.reason(), request.requestId()));
    }

    public record GrantRequest(Integer amount, String reason, String requestId) {}
}
