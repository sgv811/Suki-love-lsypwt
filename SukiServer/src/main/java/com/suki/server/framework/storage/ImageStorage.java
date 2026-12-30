package com.suki.server.framework.storage;

/**
 * 支持服务端图片缩放的存储接口，供相册缩略图使用。
 */
public interface ImageStorage extends FileStorage
{
    StorageResource openResized(String objectKey, int maxSide);

    void saveResized(String sourceKey, String targetKey, int maxSide);
}