package com.suki.server.module.album.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.suki.server.module.album.entity.SukiAlbumObjectCleanup;
import org.apache.ibatis.annotations.Param;

/**
 * OSS 清理队列数据访问，仅入队/延期的合并写入使用 XML。
 */
public interface SukiAlbumObjectCleanupMapper extends BaseMapper<SukiAlbumObjectCleanup>
{
    int ensureQueued(@Param("objectKey") String objectKey, @Param("cleanupAt") java.time.LocalDateTime cleanupAt);

    int defer(@Param("objectKey") String objectKey);
}