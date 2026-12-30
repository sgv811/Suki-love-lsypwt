package com.suki.server.module.admin.controller;

import com.suki.server.framework.storage.SignedObjectStorage.ReadLink;
import com.suki.server.module.admin.service.impl.AdminPreviewService;
import com.suki.server.module.admin.service.impl.AdminPreviewService.MediaRef;
import com.suki.server.module.album.dto.response.PhotoPageResponse;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/media")
@RequiredArgsConstructor
public class AdminPreviewController
{
    private final AdminPreviewService preview;

    @PostMapping("/preview-links")
    public ResponseEntity<Map<String, ReadLink>> previews(@RequestBody List<MediaRef> items)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.previews(items));
    }

    @GetMapping("/videos/{id}/playback")
    public ResponseEntity<ReadLink> playback(@PathVariable String id)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.video(id));
    }

    @GetMapping("/photos/{id}/original")
    public ResponseEntity<ReadLink> original(@PathVariable String id)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.photo(id));
    }

    @GetMapping("/albums/{id}/photos")
    public ResponseEntity<PhotoPageResponse> albumPhotos(@PathVariable String id,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.albumPhotos(id, page, size));
    }
}
