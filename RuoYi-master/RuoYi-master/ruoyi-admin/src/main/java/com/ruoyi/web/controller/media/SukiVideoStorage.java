package com.ruoyi.web.controller.media;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.ObjectMetadata;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class SukiVideoStorage
{
    private static final Logger LOG = LoggerFactory.getLogger(SukiVideoStorage.class);
    public static final String VIDEO_TYPE = "video/mp4";
    public static final String THUMBNAIL_TYPE = "image/jpeg";
    public static final long MAX_BYTES = 24L * 1024 * 1024;
    private static final Set<String> MP4_BRANDS = Set.of(
            "isom", "iso2", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "dash", "M4V ", "MSNV");

    private final String bucket;
    private final OSS client;

    public SukiVideoStorage(@Value("${suki.media.bucket:}") String bucket, @Value("${suki.media.region:}") String region,
            @Value("${suki.media.endpoint:}") String endpoint, @Value("${suki.media.access-key-id:}") String keyId,
            @Value("${suki.media.access-key-secret:}") String secret)
    {
        this.bucket = bucket;
        if (bucket.isBlank() || region.isBlank() || endpoint.isBlank() || keyId.isBlank() || secret.isBlank())
        {
            client = null;
            return;
        }
        ClientBuilderConfiguration config = new ClientBuilderConfiguration();
        config.setSignatureVersion(SignVersion.V4);
        config.setConnectionTimeout(5000);
        config.setSocketTimeout(30000);
        client = OSSClientBuilder.create().endpoint(endpoint).region(region)
                .credentialsProvider(new DefaultCredentialProvider(keyId, secret)).clientConfiguration(config).build();
    }

    public boolean ready()
    {
        return client != null;
    }

    public Upload stage(String contentType, long length, InputStream body) throws IOException
    {
        requireReady();
        if (contentType == null || !VIDEO_TYPE.equalsIgnoreCase(contentType.split(";", 2)[0].trim()))
        {
            throw new VideoError(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type 必须为 video/mp4");
        }
        if (length < 0) throw new VideoError(HttpStatus.LENGTH_REQUIRED, "需要提供 Content-Length");
        if (length < 16) throw new VideoError(HttpStatus.BAD_REQUEST, "MP4 文件为空或不完整");
        if (length > MAX_BYTES) throw new VideoError(HttpStatus.PAYLOAD_TOO_LARGE, "视频不能超过 24 MiB");

        BufferedInputStream input = new BufferedInputStream(body);
        input.mark(12);
        byte[] header = input.readNBytes(12);
        long boxSize = header.length == 12 ? Integer.toUnsignedLong(ByteBuffer.wrap(header).getInt()) : 0;
        if (boxSize < 16 || boxSize > length
                || !"ftyp".equals(new String(header, 4, 4, StandardCharsets.US_ASCII))
                || !MP4_BRANDS.contains(new String(header, 8, 4, StandardCharsets.US_ASCII)))
        {
            throw new VideoError(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "只支持标准 MP4 视频");
        }
        input.reset();
        MessageDigest digest;
        try
        {
            digest = MessageDigest.getInstance("SHA-256");
        }
        catch (NoSuchAlgorithmException error)
        {
            throw new IllegalStateException(error);
        }
        Path file = Files.createTempFile("suki-video-", ".mp4");
        boolean complete = false;
        try
        {
            long copied = 0;
            try (var output = Files.newOutputStream(file))
            {
                DigestInputStream hashing = new DigestInputStream(input, digest);
                byte[] buffer = new byte[8192];
                while (copied < length)
                {
                    int read = hashing.read(buffer, 0, (int) Math.min(buffer.length, length - copied));
                    if (read < 0) throw new VideoError(HttpStatus.BAD_REQUEST, "MP4 文件长度与请求声明不一致");
                    output.write(buffer, 0, read);
                    copied += read;
                }
                if (input.read() != -1) throw new VideoError(HttpStatus.BAD_REQUEST, "MP4 文件长度与请求声明不一致");
            }
            complete = true;
            return new Upload(file, length, digest.digest());
        }
        finally
        {
            if (!complete) Files.deleteIfExists(file);
        }
    }

    public void put(String key, Upload upload)
    {
        requireReady();
        try
        {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(VIDEO_TYPE);
            metadata.setContentLength(upload.size());
            client.putObject(bucket, key, upload.file().toFile(), metadata);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    public void putThumbnail(String key, byte[] bytes)
    {
        requireReady();
        if (bytes == null || bytes.length < 16 || bytes.length > 128 * 1024
                || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8
                || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9)
        {
            throw new VideoError(HttpStatus.BAD_REQUEST, "缩略图必须为不超过 128 KiB 的 JPEG 图片");
        }
        try
        {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(THUMBNAIL_TYPE);
            metadata.setContentLength(bytes.length);
            client.putObject(bucket, key, new java.io.ByteArrayInputStream(bytes), metadata);
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    public void downloadThumbnail(String key, HttpServletResponse response) throws IOException
    {
        requireReady();
        try (OSSObject object = client.getObject(bucket, key))
        {
            response.setContentType(THUMBNAIL_TYPE);
            response.setContentLengthLong(object.getObjectMetadata().getContentLength());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, max-age=3600");
            response.setHeader("X-Content-Type-Options", "nosniff");
            object.getObjectContent().transferTo(response.getOutputStream());
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    public void download(String key, String id, HttpServletResponse response) throws IOException
    {
        requireReady();
        try (OSSObject object = client.getObject(bucket, key))
        {
            response.setContentType(VIDEO_TYPE);
            response.setContentLengthLong(object.getObjectMetadata().getContentLength());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + ".mp4\"");
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            object.getObjectContent().transferTo(response.getOutputStream());
        }
        catch (OSSException | ClientException error)
        {
            throw storageFailure(error);
        }
    }

    private static VideoError storageFailure(RuntimeException error)
    {
        if (error instanceof OSSException oss && "NoSuchKey".equals(oss.getErrorCode()))
        {
            return new VideoError(HttpStatus.NOT_FOUND, "视频不存在");
        }
        LOG.warn("Suki OSS request failed: {}",
                error instanceof OSSException oss ? oss.getErrorCode() : error.getClass().getSimpleName());
        return new VideoError(HttpStatus.BAD_GATEWAY, "OSS 暂不可用");
    }

    private void requireReady()
    {
        if (!ready()) throw new VideoError(HttpStatus.SERVICE_UNAVAILABLE, "文件服务尚未配置");
    }

    @PreDestroy
    public void close()
    {
        if (client != null) client.shutdown();
    }

    public record Upload(Path file, long size, byte[] hash) implements AutoCloseable
    {
        @Override
        public void close() throws IOException
        {
            Files.deleteIfExists(file);
        }
    }

    public static final class VideoError extends RuntimeException
    {
        private final HttpStatus status;

        public VideoError(HttpStatus status, String message)
        {
            super(message);
            this.status = status;
        }

        public HttpStatus status()
        {
            return status;
        }
    }
}
