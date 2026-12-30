package com.suki.server.module.sukilog.support;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.framework.storage.StagedFile;
import com.suki.server.module.sukilog.domain.MediaTypes;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * 视频格式校验与临时文件落盘，属于 SukiLog 业务规则，不依赖具体存储实现。
 */
public final class VideoStaging
{
    private static final Set<String> MP4_BRANDS = Set.of(
            "isom", "iso2", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "dash", "M4V ", "MSNV");

    private VideoStaging()
    {
    }

    public static StagedFile stage(String contentType, long length, long maxBytes, InputStream body) throws IOException
    {
        if (contentType == null || !MediaTypes.VIDEO_MP4.equalsIgnoreCase(contentType.split(";", 2)[0].trim()))
        {
            throw invalid(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ApiMessages.VIDEO_CONTENT_TYPE);
        }
        if (length < 0)
        {
            throw invalid(HttpStatus.LENGTH_REQUIRED, ApiMessages.LENGTH_REQUIRED);
        }
        if (length < 16)
        {
            throw invalid(HttpStatus.BAD_REQUEST, ApiMessages.VIDEO_EMPTY);
        }
        if (length > maxBytes)
        {
            throw invalid(HttpStatus.PAYLOAD_TOO_LARGE, ApiMessages.VIDEO_TOO_LARGE);
        }

        BufferedInputStream input = new BufferedInputStream(body);
        input.mark(12);
        validateMp4Header(input.readNBytes(12), length);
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
            try (OutputStream output = Files.newOutputStream(file))
            {
                DigestInputStream hashing = new DigestInputStream(input, digest);
                byte[] buffer = new byte[8192];
                while (copied < length)
                {
                    int read = hashing.read(buffer, 0, (int) Math.min(buffer.length, length - copied));
                    if (read < 0)
                    {
                        throw invalid(HttpStatus.BAD_REQUEST, ApiMessages.VIDEO_LENGTH_MISMATCH);
                    }
                    output.write(buffer, 0, read);
                    copied += read;
                }
                if (input.read() != -1)
                {
                    throw invalid(HttpStatus.BAD_REQUEST, ApiMessages.VIDEO_LENGTH_MISMATCH);
                }
            }
            complete = true;
            return new StagedFile(file, length, digest.digest());
        }
        finally
        {
            if (!complete)
            {
                Files.deleteIfExists(file);
            }
        }
    }

    public static void validateMp4Header(byte[] header, long length)
    {
        long boxSize = header.length == 12 ? Integer.toUnsignedLong(ByteBuffer.wrap(header).getInt()) : 0;
        if (boxSize < 16 || boxSize > length
                || !"ftyp".equals(new String(header, 4, 4, StandardCharsets.US_ASCII))
                || !MP4_BRANDS.contains(new String(header, 8, 4, StandardCharsets.US_ASCII)))
        {
            throw invalid(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ApiMessages.VIDEO_FORMAT);
        }
    }

    public static void validateThumbnail(byte[] image, long maxBytes)
    {
        if (image == null || image.length < 16 || image.length > maxBytes
                || image[0] != (byte) 0xff || image[1] != (byte) 0xd8
                || image[image.length - 2] != (byte) 0xff || image[image.length - 1] != (byte) 0xd9)
        {
            throw invalid(HttpStatus.BAD_REQUEST, ApiMessages.VIDEO_THUMBNAIL_INVALID);
        }
    }

    private static ApiException invalid(HttpStatus status, String message)
    {
        return new ApiException(status, ApiErrorCode.INVALID_VIDEO, message);
    }
}