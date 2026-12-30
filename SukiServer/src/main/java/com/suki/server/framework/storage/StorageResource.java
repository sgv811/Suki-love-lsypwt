package com.suki.server.framework.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * 可流式读取的存储对象。调用方必须使用 try-with-resources 关闭。
 */
public record StorageResource(InputStream stream, long contentLength, String contentType) implements AutoCloseable
{
    @Override
    public void close() throws IOException
    {
        if (stream != null)
        {
            stream.close();
        }
    }
}