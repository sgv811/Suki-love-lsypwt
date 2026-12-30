package com.suki.server.module.album.support;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.HttpStatus;

/**
 * 相册 JPEG 校验，属于相册业务规则。
 */
public final class JpegValidator
{
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = 12_000_000L;

    private JpegValidator()
    {
    }

    public static void validate(byte[] bytes)
    {
        if (bytes.length < 4 || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8
                || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9)
        {
            throw invalid(ApiMessages.JPEG_INVALID);
        }
        var readers = ImageIO.getImageReadersByFormatName("JPEG");
        if (!readers.hasNext())
        {
            throw invalid(ApiMessages.JPEG_UNDECODABLE);
        }
        var reader = readers.next();
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes)))
        {
            reader.setInput(input);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS)
            {
                throw invalid(ApiMessages.JPEG_TOO_LARGE_DIMENSION);
            }
            reader.read(0).flush();
        }
        catch (IOException failure)
        {
            throw invalid(ApiMessages.JPEG_UNDECODABLE);
        }
        finally
        {
            reader.dispose();
        }
    }

    private static ApiException invalid(String message)
    {
        return new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_ALBUM_REQUEST, message);
    }
}