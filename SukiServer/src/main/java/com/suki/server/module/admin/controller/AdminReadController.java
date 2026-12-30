package com.suki.server.module.admin.controller;

import com.suki.server.module.admin.service.impl.AdminReadService;
import com.suki.server.module.admin.service.impl.ServerStatusService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminReadController
{
    private final AdminReadService admin;
    private final ServerStatusService serverStatus;

    @GetMapping("/server-status")
    public ResponseEntity<ServerStatusService.Snapshot> serverStatus()
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(serverStatus.snapshot());
    }

    @GetMapping("/overview")
    public ResponseEntity<AdminReadService.Summary> overview()
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(admin.overview());
    }

    @GetMapping("/records/{view}")
    public ResponseEntity<AdminReadService.Page> records(
            @PathVariable String view,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "") String q,
            @RequestParam Map<String, String> query)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(admin.list(view, page, size, q, query));
    }
}
