package com.suki.server.module.identity.service.impl;

import com.suki.server.common.exception.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CoupleBackgroundService
{
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_SIDE = 2048;
    private static final Revision NEVER_SET = new Revision(0, false);
    private final JdbcTemplate jdbc;

    public Manifest manifest(long coupleId)
    {
        var rows = jdbc.query("""
                SELECT target, revision, image IS NOT NULL AS custom_image
                FROM suki_couple_background WHERE couple_id=?
                """, (row, index) -> new Slot(row.getString("target"),
                new Revision(row.getLong("revision"), row.getBoolean("custom_image"))), coupleId);
        return new Manifest(
                rows.stream().filter(row -> row.target().equals("home")).map(Slot::revision).findFirst().orElse(NEVER_SET),
                rows.stream().filter(row -> row.target().equals("space")).map(Slot::revision).findFirst().orElse(NEVER_SET));
    }

    public byte[] image(long coupleId, String target, long revision)
    {
        validateTarget(target);
        return jdbc.query("""
                SELECT image FROM suki_couple_background
                WHERE couple_id=? AND target=? AND revision=? AND image IS NOT NULL
                """, (row, index) -> row.getBytes("image"), coupleId, target, revision).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BACKGROUND_NOT_FOUND", "背景图片已更新或不存在"));
    }

    public Revision save(long coupleId, String target, long expected, byte[] image)
    {
        validateTarget(target);
        if (expected < 0 || expected == Long.MAX_VALUE) throw invalid("背景版本无效");
        if (image != null) validateImage(image);
        long next = expected + 1;
        if (expected == 0)
        {
            try
            {
                jdbc.update("""
                        INSERT INTO suki_couple_background (couple_id,target,revision,image) VALUES (?,?,?,?)
                        """, coupleId, target, next, image);
            }
            catch (DuplicateKeyException failure)
            {
                throw conflict();
            }
        }
        else
        {
            int updated = jdbc.update("""
                    UPDATE suki_couple_background SET revision=?, image=?
                    WHERE couple_id=? AND target=? AND revision=?
                    """, next, image, coupleId, target, expected);
            if (updated == 0) throw conflict();
        }
        return new Revision(next, image != null);
    }

    private static void validateTarget(String target)
    {
        if (!"home".equals(target) && !"space".equals(target)) throw invalid("背景类型无效");
    }

    private static void validateImage(byte[] image)
    {
        if (image.length > MAX_BYTES)
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "BACKGROUND_TOO_LARGE", "背景图片不能超过 2 MiB");
        if (image.length < 4 || image[0] != (byte) 0xff || image[1] != (byte) 0xd8
                || image[image.length - 2] != (byte) 0xff || image[image.length - 1] != (byte) 0xd9)
            throw invalid("背景图片必须为 JPEG");
        var readers = ImageIO.getImageReadersByFormatName("JPEG");
        if (!readers.hasNext()) throw invalid("服务器无法读取 JPEG");
        var reader = readers.next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(image)))
        {
            reader.setInput(input);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE) throw invalid("背景尺寸无效");
            reader.read(0).flush();
        }
        catch (IOException failure)
        {
            throw invalid("背景图片无法读取");
        }
        finally
        {
            reader.dispose();
        }
    }

    private static ApiException conflict()
    {
        return new ApiException(HttpStatus.CONFLICT, "BACKGROUND_VERSION_CONFLICT", "对方刚更新了这个背景，请查看后重新保存");
    }

    private static ApiException invalid(String message)
    {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BACKGROUND", message);
    }

    private record Slot(String target, Revision revision) {}
    public record Revision(long revision, boolean customImage) {}
    public record Manifest(Revision home, Revision space)
    {
        public String etag()
        {
            return "\"" + home.revision() + "-" + space.revision() + "\"";
        }
    }
}
