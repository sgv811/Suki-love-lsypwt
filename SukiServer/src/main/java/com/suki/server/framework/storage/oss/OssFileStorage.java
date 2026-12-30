package com.suki.server.framework.storage.oss;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.common.utils.BinaryUtil;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.CopyObjectRequest;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.ResponseHeaderOverrides;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.ProcessObjectRequest;
import com.aliyun.oss.model.PutObjectRequest;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.config.properties.MediaProperties;
import com.suki.server.framework.storage.ImageStorage;
import com.suki.server.framework.storage.SignedObjectStorage;
import com.suki.server.framework.storage.StorageError;
import com.suki.server.framework.storage.StorageException;
import com.suki.server.framework.storage.StorageResource;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 阿里云 OSS 实现。所有 OSS SDK 类型都封装在本类中。
 */
@Slf4j
@Component
public class OssFileStorage implements ImageStorage, SignedObjectStorage
{
    private static final long UPLOAD_SECONDS = 600;
    private static final long READ_SECONDS = 900;
    private static final long APK_DOWNLOAD_SECONDS = 300;

    private final MediaProperties properties;
    private final OSS client;
    private final OSS publicClient;
    private final OSS playbackClient;
    private final OSS apkDownloadClient;

    public OssFileStorage(MediaProperties properties)
    {
        this.properties = properties;
        URI apkOrigin = properties.getApkDownloadEndpoint().isBlank()
                ? null : httpsOrigin(properties.getApkDownloadEndpoint());
        if (apkOrigin != null)
        {
            String host = apkOrigin.getHost().toLowerCase(Locale.ROOT);
            if (host.equals("aliyuncs.com") || host.endsWith(".aliyuncs.com"))
            {
                throw new IllegalArgumentException("SUKI_APK_DOWNLOAD_ENDPOINT requires a custom OSS domain");
            }
        }
        if (properties.getBucket().isBlank() || properties.getRegion().isBlank()
                || properties.getEndpoint().isBlank() || properties.getAccessKeyId().isBlank()
                || properties.getAccessKeySecret().isBlank())
        {
            client = null;
            publicClient = null;
            playbackClient = null;
            apkDownloadClient = null;
            return;
        }
        String publicEndpoint = properties.getPublicEndpoint().isBlank()
                ? "https://oss-" + properties.getRegion() + ".aliyuncs.com" : properties.getPublicEndpoint();
        URI publicOrigin = httpsOrigin(publicEndpoint);
        URI playbackOrigin = properties.getPlaybackEndpoint().isBlank()
                ? publicOrigin : httpsOrigin(properties.getPlaybackEndpoint());
        client = newClient(properties.getEndpoint());
        publicClient = newClient(publicOrigin.toString());
        playbackClient = playbackOrigin.equals(publicOrigin)
                ? publicClient : newClient(playbackOrigin.toString());
        apkDownloadClient = apkOrigin == null ? null : newClient(apkOrigin.toString(), true);
    }

    private static URI httpsOrigin(String value)
    {
        URI uri = URI.create(value);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (!uri.getPath().isEmpty() && !"/".equals(uri.getPath())))
        {
            throw new IllegalArgumentException("OSS public, playback and APK download endpoints must be HTTPS origins");
        }
        return uri;
    }

    private OSS newClient(String endpoint)
    {
        return newClient(endpoint, false);
    }

    private OSS newClient(String endpoint, boolean cname)
    {
        ClientBuilderConfiguration config = new ClientBuilderConfiguration();
        if (cname) config.setSupportCname(true);
        config.setSignatureVersion(SignVersion.V4);
        config.setConnectionTimeout(5000);
        config.setSocketTimeout(30000);
        return OSSClientBuilder.create()
                .endpoint(endpoint)
                .region(properties.getRegion())
                .credentialsProvider(new DefaultCredentialProvider(properties.getAccessKeyId(),
                        properties.getAccessKeySecret()))
                .clientConfiguration(config)
                .build();
    }

    @Override
    public boolean ready()
    {
        return client != null;
    }

    @Override
    public void put(String objectKey, Path file, long size, String contentType)
    {
        put(objectKey, file, size, contentType, null);
    }

    @Override
    public void put(String objectKey, Path file, long size, String contentType, LongConsumer progress)
    {
        requireReady();
        try
        {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(contentType);
            metadata.setContentLength(size);
            var request = new PutObjectRequest(properties.getBucket(), objectKey, file.toFile(), metadata);
            if (progress != null)
            {
                var sent = new AtomicLong();
                request.setProgressListener(event -> {
                    switch (event.getEventType())
                    {
                        case REQUEST_CONTENT_LENGTH_EVENT -> {
                            sent.set(0L);
                            progress.accept(0L);
                        }
                        case REQUEST_BYTE_TRANSFER_EVENT -> progress.accept(Math.min(size, sent.addAndGet(event.getBytes())));
                        default -> { }
                    }
                });
            }
            client.putObject(request);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public void putBytes(String objectKey, byte[] bytes, String contentType)
    {
        requireReady();
        try (InputStream input = new ByteArrayInputStream(bytes))
        {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(contentType);
            metadata.setContentLength(bytes.length);
            client.putObject(properties.getBucket(), objectKey, input, metadata);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
        catch (IOException error)
        {
            throw new IllegalStateException(error);
        }
    }

    @Override
    public StorageResource open(String objectKey)
    {
        requireReady();
        try
        {
            return resource(client.getObject(properties.getBucket(), objectKey), null);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public StorageResource openResized(String objectKey, int maxSide)
    {
        requireReady();
        GetObjectRequest request = new GetObjectRequest(properties.getBucket(), objectKey);
        request.setProcess(process(maxSide));
        try
        {
            return resource(client.getObject(request), "image/jpeg");
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public void saveResized(String sourceKey, String targetKey, int maxSide)
    {
        requireReady();
        try
        {
            if (client.doesObjectExist(properties.getBucket(), targetKey))
            {
                return;
            }
            String process = process(maxSide) + "|sys/saveas,o_"
                    + BinaryUtil.toBase64String(targetKey.getBytes(StandardCharsets.UTF_8))
                    + ",b_" + BinaryUtil.toBase64String(properties.getBucket().getBytes(StandardCharsets.UTF_8));
            var result = client.processObject(new ProcessObjectRequest(properties.getBucket(), sourceKey, process));
            try (InputStream response = result.getResponse().getContent())
            {
                if (response != null)
                {
                    response.transferTo(OutputStream.nullOutputStream());
                }
            }
            if (!client.doesObjectExist(properties.getBucket(), targetKey))
            {
                throw new StorageException(StorageError.BAD_GATEWAY, ApiMessages.THUMBNAIL_NOT_SAVED);
            }
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
        catch (IOException error)
        {
            throw new StorageException(StorageError.BAD_GATEWAY, ApiMessages.THUMBNAIL_PROCESS_FAILED);
        }
    }

    @Override
    public void delete(String objectKey)
    {
        requireReady();
        try
        {
            client.deleteObject(properties.getBucket(), objectKey);
        }
        catch (OSSException error)
        {
            if (!"NoSuchKey".equals(error.getErrorCode()))
            {
                throw storageFailure(error);
            }
        }
        catch (ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public UploadLink signUpload(String key, String type, long size, String contentMd5, String sha256)
    {
        requireReady();
        Instant expires = Instant.now().plusSeconds(UPLOAD_SECONDS);
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(properties.getBucket(), key, HttpMethod.PUT);
        request.setExpiration(Date.from(expires));
        request.setContentType(type);
        request.setContentMD5(contentMd5);
        request.setUserMetadata(Map.of("suki-sha256", sha256));
        request.addHeader("Content-Length", Long.toString(size));
        request.setAdditionalHeaderNames(Set.of("content-length"));

        Map<String, String> headers = Map.of("Content-Type", type, "Content-MD5", contentMd5,
                "Content-Length", Long.toString(size), "x-oss-meta-suki-sha256", sha256);
        return new UploadLink(sign(publicClient, request), headers, expires.getEpochSecond());
    }

    @Override
    public UploadLink signApkUpload(String key, long size)
    {
        requireReady();
        String type = "application/vnd.android.package-archive";
        Instant expires = Instant.now().plusSeconds(UPLOAD_SECONDS);
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(properties.getBucket(), key, HttpMethod.PUT);
        request.setExpiration(Date.from(expires));
        request.setContentType(type);
        request.addHeader("Content-Length", Long.toString(size));
        request.setAdditionalHeaderNames(Set.of("content-length"));
        // Browsers set Content-Length themselves from the File passed to XMLHttpRequest.
        return new UploadLink(sign(apkDownloadClient == null ? publicClient : apkDownloadClient, request),
                Map.of("Content-Type", type), expires.getEpochSecond());
    }

    @Override
    public ReadLink signRead(String key, boolean resizeImage)
    {
        requireReady();
        Instant expires = Instant.now().plusSeconds(READ_SECONDS);
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(properties.getBucket(), key, HttpMethod.GET);
        request.setExpiration(Date.from(expires));
        ResponseHeaderOverrides headers = new ResponseHeaderOverrides();
        headers.setContentDisposition("inline");
        headers.setCacheControl("private, no-store");
        request.setResponseHeaders(headers);
        if (resizeImage)
        {
            request.setProcess(process(320));
        }
        return new ReadLink(sign(playbackClient, request), expires.getEpochSecond());
    }

    @Override
    public Optional<URI> signApkDownload(String key, String filename)
    {
        if (apkDownloadClient == null) return Optional.empty();
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(properties.getBucket(), key, HttpMethod.GET);
        request.setExpiration(Date.from(Instant.now().plusSeconds(APK_DOWNLOAD_SECONDS)));
        ResponseHeaderOverrides headers = new ResponseHeaderOverrides();
        headers.setContentDisposition("attachment; filename=\"" + filename + "\"");
        headers.setCacheControl("private, no-store");
        request.setResponseHeaders(headers);
        return Optional.of(URI.create(sign(apkDownloadClient, request)));
    }

    private static String sign(OSS signer, GeneratePresignedUrlRequest request)
    {
        try
        {
            return signer.generatePresignedUrl(request).toExternalForm();
        }
        catch (ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public ObjectInfo inspect(String key)
    {
        requireReady();
        try
        {
            ObjectMetadata metadata = client.headObject(properties.getBucket(), key);
            return new ObjectInfo(metadata.getContentLength(), metadata.getContentType(), metadata.getETag(),
                    metadata.getVersionId(), metadata.getUserMetadata().get("suki-sha256"));
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public byte[] readRange(String key, ObjectInfo info, long start, int length) throws IOException
    {
        requireReady();
        GetObjectRequest request = new GetObjectRequest(properties.getBucket(), key, info.versionId());
        request.setRange(start, start + length - 1);
        request.setMatchingETagConstraints(List.of(info.etag()));
        try (StorageResource data = resource(client.getObject(request), null))
        {
            return data.stream().readNBytes(length);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    @Override
    public void promote(String source, String target, ObjectInfo sourceInfo)
    {
        requireReady();
        String bucket = properties.getBucket();
        CopyObjectRequest request = new CopyObjectRequest(bucket, source, sourceInfo.versionId(), bucket, target);
        request.setMatchingETagConstraints(List.of(sourceInfo.etag()));
        try
        {
            client.copyObject(request);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    private static String process(int maxSide)
    {
        return "image/resize,l_" + maxSide + ",limit_1/format,jpg";
    }

    private static StorageResource resource(OSSObject object, String forcedContentType)
    {
        InputStream stream = new FilterInputStream(object.getObjectContent())
        {
            @Override
            public void close() throws IOException
            {
                try
                {
                    super.close();
                }
                finally
                {
                    object.close();
                }
            }
        };
        String contentType = forcedContentType != null
                ? forcedContentType : object.getObjectMetadata().getContentType();
        return new StorageResource(stream, object.getObjectMetadata().getContentLength(), contentType);
    }

    private static StorageException storageFailure(RuntimeException error)
    {
        if (error instanceof OSSException oss && "NoSuchKey".equals(oss.getErrorCode()))
        {
            return new StorageException(StorageError.NOT_FOUND, ApiMessages.VIDEO_MISSING);
        }
        log.warn("Suki OSS request failed: {}",
                error instanceof OSSException oss ? oss.getErrorCode() : error.getClass().getSimpleName());
        return new StorageException(StorageError.BAD_GATEWAY, ApiMessages.OSS_UNAVAILABLE);
    }

    private void requireReady()
    {
        if (!ready())
        {
            throw new StorageException(StorageError.NOT_CONFIGURED, ApiMessages.STORAGE_NOT_CONFIGURED);
        }
    }

    @PreDestroy
    public void close()
    {
        if (client != null)
        {
            client.shutdown();
            publicClient.shutdown();
            if (playbackClient != publicClient)
            {
                playbackClient.shutdown();
            }
            if (apkDownloadClient != null)
            {
                apkDownloadClient.shutdown();
            }
        }
    }
}
