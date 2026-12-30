package com.suki.server.framework.storage;

import java.nio.file.Path;
import java.util.function.LongConsumer;

/**
 * 通用文件存储接口。业务层只依赖本接口，不感知 OSS/AWS 等具体实现。
 */
public interface FileStorage
{
    boolean ready();

    void put(String objectKey, Path file, long size, String contentType);

    default void put(String objectKey, Path file, long size, String contentType, LongConsumer progress)
    {
        put(objectKey, file, size, contentType);
        progress.accept(size);
    }

    void putBytes(String objectKey, byte[] bytes, String contentType);

    StorageResource open(String objectKey);

    void delete(String objectKey);
}
