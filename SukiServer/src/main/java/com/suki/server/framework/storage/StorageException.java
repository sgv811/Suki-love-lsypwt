package com.suki.server.framework.storage;

/**
 * 存储层异常，不携带 HTTP 状态码，避免基础设施依赖 Web 层。
 */
public class StorageException extends RuntimeException
{
    private final StorageError error;

    public StorageException(StorageError error, String message)
    {
        super(message);
        this.error = error;
    }

    public StorageError error()
    {
        return error;
    }
}