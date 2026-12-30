package com.suki.server.framework.storage;

/**
 * 存储层错误类型，由 Web 层负责转换为 HTTP 状态码。
 */
public enum StorageError
{
    NOT_FOUND,
    NOT_CONFIGURED,
    BAD_GATEWAY
}