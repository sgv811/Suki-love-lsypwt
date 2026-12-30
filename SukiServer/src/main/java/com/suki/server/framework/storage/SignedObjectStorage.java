package com.suki.server.framework.storage;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Optional;

public interface SignedObjectStorage
{
    UploadLink signUpload(String key, String type, long size, String contentMd5, String sha256);

    UploadLink signApkUpload(String key, long size);

    ReadLink signRead(String key, boolean resizeImage);

    Optional<URI> signApkDownload(String key, String filename);

    ObjectInfo inspect(String key);

    byte[] readRange(String key, ObjectInfo object, long start, int length) throws IOException;

    void promote(String source, String target, ObjectInfo object);

    record UploadLink(String url, Map<String, String> headers, long expiresAt) {}

    record ReadLink(String url, long expiresAt) {}

    record ObjectInfo(long size, String type, String etag, String versionId, String sha256) {}
}
