package com.suki.server.module.identity.service.impl;

import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.facade.AuthContext;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserAvatarService
{
    public static final int MAX_UPLOAD_BYTES = 512 * 1024;
    private static final int NORMAL_SIDE = 512;
    private static final int THUMBNAIL_SIDE = 128;
    private final JdbcTemplate jdbc;

    public Map<Long, String> adminThumbnails(List<Long> userIds)
    {
        if (userIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        Map<Long, String> thumbnails = new HashMap<>();
        jdbc.query("SELECT user_id, thumbnail_image FROM suki_user_avatar WHERE user_id IN (" + placeholders + ")",
                row -> {
                    byte[] image = row.getBytes(2);
                    if (image != null && image.length > 0)
                    {
                        thumbnails.put(row.getLong(1), "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(image));
                    }
                }, userIds.toArray());
        return thumbnails;
    }

    public Directory directory(AuthContext viewer)
    {
        var self = new Version(viewer.userId(), revision(viewer.userId()));
        if (viewer.coupleId() == null) return new Directory(self, null);
        var partner = jdbc.query("""
                SELECT m.user_id, COALESCE(a.revision, 0) AS revision
                FROM suki_couple_member m
                LEFT JOIN suki_user_avatar a ON a.user_id=m.user_id
                WHERE m.couple_id=? AND m.user_id<>?
                """, (row, index) -> new Version(row.getLong("user_id"), row.getLong("revision")),
                viewer.coupleId(), viewer.userId()).stream().findFirst().orElse(null);
        return new Directory(self, partner);
    }

    public byte[] image(long viewerId, long targetId, long revision, boolean thumbnail)
    {
        if (!thumbnail && targetId != viewerId) throw notFound();
        String column = thumbnail ? "thumbnail_image" : "normal_image";
        return jdbc.query("""
                SELECT %s FROM suki_user_avatar a WHERE a.user_id=? AND a.revision=?
                AND (a.user_id=? OR EXISTS (
                    SELECT 1 FROM suki_couple_member viewer
                    JOIN suki_couple_member target ON target.couple_id=viewer.couple_id
                    WHERE viewer.user_id=? AND target.user_id=a.user_id
                ))
                """.formatted(column), (row, index) -> row.getBytes(1), targetId, revision, viewerId, viewerId)
                .stream().findFirst()
                .orElseThrow(UserAvatarService::notFound);
    }

    @Transactional
    public Version save(long userId, byte[] upload)
    {
        BufferedImage source = decode(upload);
        byte[] normal;
        byte[] thumbnail;
        try
        {
            normal = encode(source, NORMAL_SIDE);
            thumbnail = encode(source, THUMBNAIL_SIDE);
        }
        finally
        {
            source.flush();
        }
        jdbc.queryForObject("SELECT user_id FROM suki_user WHERE user_id=? FOR UPDATE", Long.class, userId);
        long current = revision(userId);
        long next = current + 1;
        if (current == 0)
        {
            jdbc.update("INSERT INTO suki_user_avatar (user_id,revision,normal_image,thumbnail_image) VALUES (?,?,?,?)",
                    userId, next, normal, thumbnail);
        }
        else
        {
            jdbc.update("UPDATE suki_user_avatar SET revision=?, normal_image=?, thumbnail_image=? WHERE user_id=?",
                    next, normal, thumbnail, userId);
        }
        return new Version(userId, next);
    }

    private long revision(long userId)
    {
        return jdbc.query("SELECT revision FROM suki_user_avatar WHERE user_id=?",
                (row, index) -> row.getLong(1), userId).stream().findFirst().orElse(0L);
    }

    private static BufferedImage decode(byte[] bytes)
    {
        if (bytes.length > MAX_UPLOAD_BYTES)
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "AVATAR_TOO_LARGE", "头像不能超过 512 KiB");
        if (bytes.length < 4 || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8
                || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9)
            throw invalidImage();
        var readers = ImageIO.getImageReadersByFormatName("JPEG");
        if (!readers.hasNext()) throw invalidImage();
        var reader = readers.next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes)))
        {
            reader.setInput(input);
            if (reader.getWidth(0) != NORMAL_SIDE || reader.getHeight(0) != NORMAL_SIDE) throw invalidImage();
            return reader.read(0);
        }
        catch (IOException failure)
        {
            throw invalidImage();
        }
        finally
        {
            reader.dispose();
        }
    }

    private static byte[] encode(BufferedImage source, int side)
    {
        var image = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try
        {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, 0, 0, side, side, null);
        }
        finally
        {
            graphics.dispose();
        }
        try (var output = new ByteArrayOutputStream())
        {
            if (!ImageIO.write(image, "jpg", output)) throw invalidImage();
            return output.toByteArray();
        }
        catch (IOException failure)
        {
            throw invalidImage();
        }
        finally
        {
            image.flush();
        }
    }

    private static ApiException invalidImage()
    {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_AVATAR", "请选择并裁剪一张有效的头像");
    }

    private static ApiException notFound()
    {
        return new ApiException(HttpStatus.NOT_FOUND, "AVATAR_NOT_FOUND", "头像不存在或已更新");
    }

    public record Version(long userId, long revision) {}
    public record Directory(Version self, Version partner) {}
}
