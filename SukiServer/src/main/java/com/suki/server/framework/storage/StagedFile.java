package com.suki.server.framework.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 已完成长度与摘要计算的临时文件，关闭时自动删除。
 */
public record StagedFile(Path file, long size, byte[] hash) implements AutoCloseable
{
    @Override
    public void close() throws IOException
    {
        Files.deleteIfExists(file);
    }
}