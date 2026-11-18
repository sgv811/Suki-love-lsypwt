package com.ruoyi.web.controller.suki;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SukiAccounts
{
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int INVITE_SECONDS = 600;
    private static final String INVITE_LOOKUP = """
            SELECT issuer_id FROM suki_couple_invite
            WHERE code_hash = UNHEX(SHA2(?, 256)) AND expires_at > UTC_TIMESTAMP()
            """;
    // Missing accounts follow the same password verification path as existing accounts.
    private static final String DUMMY_PASSWORD = "pbkdf2-sha256$" + "0".repeat(32) + "$" + "0".repeat(64);

    private final JdbcTemplate jdbc;

    public SukiAccounts(JdbcTemplate jdbc)
    {
        this.jdbc = jdbc;
    }

    long authenticate(String username, String password)
    {
        Account account = jdbc.query("""
                SELECT user_id, password_hash, status FROM suki_user WHERE username = ?
                """, (rs, n) -> new Account(rs.getLong(1), rs.getString(2), rs.getInt(3)), username)
                .stream().findFirst().orElse(null);
        boolean correct = SukiPasswords.matches(password, account == null ? DUMMY_PASSWORD : account.passwordHash());
        if (!correct || account == null || account.status() != 1)
        {
            throw new SukiApiException(HttpStatus.UNAUTHORIZED, "LOGIN_INVALID", "账号或密码错误");
        }
        return account.id();
    }

    void register(String username, String password)
    {
        try
        {
            jdbc.update("INSERT INTO suki_user (username, password_hash, nickname) VALUES (?, ?, ?)",
                    username, SukiPasswords.hash(password), username);
        }
        catch (DuplicateKeyException error)
        {
            throw conflict("USERNAME_TAKEN", "该账号已注册，可以直接登录");
        }
    }

    Profile profile(long userId)
    {
        return jdbc.query("""
                SELECT u.user_id, u.username, u.nickname, m.couple_id, c.time_zone
                FROM suki_user u LEFT JOIN suki_couple_member m ON m.user_id = u.user_id
                LEFT JOIN suki_couple c ON c.couple_id = m.couple_id
                WHERE u.user_id = ? AND u.status = 1
                """, (rs, n) -> new Profile(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, Long.class), rs.getString(5)), userId)
                .stream().findFirst().orElseThrow(SukiAccounts::accountUnavailable);
    }

    public long adminUserCount(String query)
    {
        String pattern = query == null || query.isBlank() ? null : "%" + query.strip() + "%";
        return jdbc.queryForObject("SELECT COUNT(*) FROM suki_user WHERE (? IS NULL OR username LIKE ? OR nickname LIKE ?)",
                Long.class, pattern, pattern, pattern);
    }

    public List<AdminAccount> adminUsers(String query, int offset, int limit)
    {
        String pattern = query == null || query.isBlank() ? null : "%" + query.strip() + "%";
        return jdbc.query("""
                SELECT u.user_id, u.username, u.nickname, u.status, u.created_at, m.couple_id
                FROM suki_user u LEFT JOIN suki_couple_member m ON m.user_id=u.user_id
                WHERE (? IS NULL OR u.username LIKE ? OR u.nickname LIKE ?)
                ORDER BY u.user_id DESC LIMIT ? OFFSET ?
                """, (rs, n) -> new AdminAccount(rs.getLong("user_id"), rs.getString("username"),
                rs.getString("nickname"), rs.getInt("status"), rs.getTimestamp("created_at").toInstant(),
                rs.getObject("couple_id", Long.class)), pattern, pattern, pattern, limit, offset);
    }

    public AdminAccount createAdminUser(String username, String nickname, String password)
    {
        String normalized = normalizeUsername(username);
        validateAdminProfile(nickname, password);
        try
        {
            jdbc.update("INSERT INTO suki_user (username, password_hash, nickname) VALUES (?, ?, ?)",
                    normalized, SukiPasswords.hash(password), nickname.strip());
        }
        catch (DuplicateKeyException error)
        {
            throw conflict("USERNAME_TAKEN", "该账号已注册");
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return adminUser(id);
    }

    public AdminAccount updateAdminUser(long userId, String username, String nickname, int status)
    {
        String normalized = normalizeUsername(username);
        if (nickname == null || nickname.isBlank() || nickname.strip().length() > 64 || !Set.of(0, 1).contains(status))
        {
            throw new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "昵称不能为空且最多64字，账号状态无效");
        }
        try
        {
            if (jdbc.update("UPDATE suki_user SET username=?, nickname=?, status=? WHERE user_id=?",
                    normalized, nickname.strip(), status, userId) == 0) throw accountUnavailable();
        }
        catch (DuplicateKeyException error)
        {
            throw conflict("USERNAME_TAKEN", "该账号已注册");
        }
        return adminUser(userId);
    }

    public void resetAdminPassword(long userId, String password)
    {
        validateAdminPassword(password);
        if (jdbc.update("UPDATE suki_user SET password_hash=? WHERE user_id=?",
                SukiPasswords.hash(password), userId) == 0) throw accountUnavailable();
    }

    public void deactivateAdminUser(long userId)
    {
        if (jdbc.update("UPDATE suki_user SET status=0 WHERE user_id=? AND status<>0", userId) == 0)
        {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM suki_user WHERE user_id=?", Integer.class, userId) == 0)
                throw accountUnavailable();
        }
    }

    public boolean isActiveUser(long userId)
    {
        return jdbc.query("SELECT status FROM suki_user WHERE user_id=?", (rs, n) -> rs.getInt(1), userId)
                .stream().anyMatch(status -> status == 1);
    }

    private AdminAccount adminUser(long userId)
    {
        return jdbc.query("""
                SELECT u.user_id,u.username,u.nickname,u.status,u.created_at,m.couple_id
                FROM suki_user u LEFT JOIN suki_couple_member m ON m.user_id=u.user_id WHERE u.user_id=?
                """, (rs, n) -> new AdminAccount(rs.getLong("user_id"), rs.getString("username"),
                rs.getString("nickname"), rs.getInt("status"), rs.getTimestamp("created_at").toInstant(),
                rs.getObject("couple_id", Long.class)), userId).stream().findFirst().orElseThrow(SukiAccounts::accountUnavailable);
    }

    private static String normalizeUsername(String value)
    {
        String username = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_.-]{3,32}"))
            throw new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "账号应为 3 到 32 位字母、数字、下划线、点或连字符");
        return username;
    }

    private static void validateAdminProfile(String nickname, String password)
    {
        if (nickname == null || nickname.isBlank() || nickname.strip().length() > 64)
            throw new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "昵称不能为空且最多64字");
        validateAdminPassword(password);
    }

    private static void validateAdminPassword(String password)
    {
        if (password == null || password.length() < 8 || password.length() > 128)
            throw new SukiApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "密码长度应为 8 到 128 位");
    }

    @Transactional
    public Invite issueInvite(long userId, String requestedCode)
    {
        lockAccount(userId);
        requireUnbound(userId);
        jdbc.update("DELETE FROM suki_couple_invite WHERE issuer_id = ?", userId);
        for (int attempt = 0; attempt < (requestedCode == null ? 5 : 1); attempt++)
        {
            String code = requestedCode == null ? String.format(Locale.ROOT, "%04d", RANDOM.nextInt(10_000)) : requestedCode;
            jdbc.update("""
                    DELETE FROM suki_couple_invite
                    WHERE code_hash = UNHEX(SHA2(?, 256)) AND expires_at <= UTC_TIMESTAMP()
                    """, code);
            try
            {
                jdbc.update("""
                        INSERT INTO suki_couple_invite (code_hash, issuer_id, expires_at)
                        VALUES (UNHEX(SHA2(?, 256)), ?, TIMESTAMPADD(SECOND, ?, UTC_TIMESTAMP()))
                        """, code, userId, INVITE_SECONDS);
                return new Invite(code, INVITE_SECONDS);
            }
            catch (DuplicateKeyException error)
            {
                if (requestedCode != null) throw conflict("INVITE_IN_USE", "该邀请码正在使用，请换一个");
            }
        }
        throw new SukiApiException(HttpStatus.SERVICE_UNAVAILABLE, "INVITE_UNAVAILABLE", "暂时无法生成邀请码");
    }

    @Transactional
    public Profile acceptInvite(long userId, String code)
    {
        long issuerId = findIssuer(INVITE_LOOKUP, code);
        if (issuerId == userId) throw conflict("INVITE_OWN_CODE", "不能使用自己创建的邀请码");
        // Lock both accounts in ID order, then recheck the invitation while holding its row lock.
        lockAccount(Math.min(userId, issuerId));
        lockAccount(Math.max(userId, issuerId));
        if (findIssuer(INVITE_LOOKUP + " FOR UPDATE", code) != issuerId) throw invalidInvite();
        requireUnbound(userId);
        requireUnbound(issuerId);

        jdbc.update("INSERT INTO suki_couple (time_zone) VALUES ('Asia/Shanghai')");
        Long coupleId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("""
                INSERT INTO suki_couple_member (user_id, couple_id, member_slot) VALUES (?, ?, 1), (?, ?, 2)
                """, issuerId, coupleId, userId, coupleId);
        jdbc.update("DELETE FROM suki_couple_invite WHERE issuer_id IN (?, ?)", issuerId, userId);
        return profile(userId);
    }

    private void lockAccount(long userId)
    {
        boolean active = jdbc.query("SELECT status FROM suki_user WHERE user_id = ? FOR UPDATE",
                (rs, n) -> rs.getInt(1), userId).stream().anyMatch(status -> status == 1);
        if (!active) throw accountUnavailable();
    }

    private void requireUnbound(long userId)
    {
        if (!jdbc.queryForList("SELECT 1 FROM suki_couple_member WHERE user_id = ? FOR UPDATE", Integer.class, userId).isEmpty())
        {
            throw conflict("COUPLE_ALREADY_BOUND", "该账号已绑定情侣空间");
        }
    }

    private long findIssuer(String sql, String code)
    {
        return jdbc.query(sql, (rs, n) -> rs.getLong(1), code).stream().findFirst().orElseThrow(SukiAccounts::invalidInvite);
    }

    private static SukiApiException invalidInvite()
    {
        return new SukiApiException(HttpStatus.NOT_FOUND, "INVITE_INVALID", "邀请码无效或已过期");
    }

    private static SukiApiException accountUnavailable()
    {
        return new SukiApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号已停用或不存在");
    }

    private static SukiApiException conflict(String code, String message)
    {
        return new SukiApiException(HttpStatus.CONFLICT, code, message);
    }

    private record Account(long id, String passwordHash, int status) {}

    public record Profile(long userId, String username, String nickname, Long coupleId, String timeZone) {}

    public record AdminAccount(long userId, String username, String nickname, int status,
            java.time.Instant createdAt, Long coupleId) {}

    public record Invite(String code, int expiresInSeconds) {}
}
