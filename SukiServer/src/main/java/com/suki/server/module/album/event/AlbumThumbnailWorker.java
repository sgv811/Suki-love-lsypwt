package com.suki.server.module.album.event;

import com.suki.server.module.album.service.AlbumService;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 相册缩略图后台生成，事务提交后投递，进程内按照片去重。
 */
@Slf4j
@Component
public class AlbumThumbnailWorker
{
    private final AlbumService albums;
    private final TaskExecutor executor;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public AlbumThumbnailWorker(AlbumService albums,
            @Qualifier("albumThumbnailExecutor") TaskExecutor executor)
    {
        this.albums = albums;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void process(AlbumThumbnailRequested event)
    {
        String photoId = event.photoId();
        if (!inFlight.add(photoId))
        {
            return;
        }
        try
        {
            executor.execute(() -> {
                try
                {
                    albums.generateThumbnail(photoId);
                }
                catch (RuntimeException failure)
                {
                    log.warn("相册缩略图后台任务失败，照片 {}，后续读取时可重试", photoId, failure);
                }
                finally
                {
                    inFlight.remove(photoId);
                }
            });
        }
        catch (TaskRejectedException failure)
        {
            inFlight.remove(photoId);
            log.warn("相册缩略图任务暂未入队，照片 {}，后续读取时可重试", photoId);
        }
    }
}