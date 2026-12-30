package com.suki.server.module.album.scheduler;

import com.suki.server.module.album.service.AlbumService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 60 秒回收未完成上传、待删除照片与 OSS 清理队列。
 */
@Component
@RequiredArgsConstructor
public class AlbumCleanupTask
{
    private final AlbumService albumService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void recoverPhotoCleanup()
    {
        albumService.recoverPhotoCleanup();
    }
}