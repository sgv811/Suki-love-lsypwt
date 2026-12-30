package com.suki.server.module.points.service.impl;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PointsService
{
    private static final long CHECK_IN_POINTS = 100L;
    private static final int PAGE_SIZE = 30;
    private final JdbcTemplate jdbc;

    public record Entry(String id, String kind, long delta, String reason, Instant createdAt) {}
    public record Page(long balance, List<Entry> items, String nextBefore) {}
    public record Balance(long balance) {}
    private record Grant(long adminId, long delta, String reason) {}

    @Transactional(readOnly = true)
    public Page page(long userId, Long before)
    {
        if (before != null && before <= 0) throw invalid("积分明细分页位置无效");
        long balance = userBalance(userId, false);
        var entries = jdbc.query("""
                SELECT id, kind, delta, reason, created_at FROM suki_points_entry
                WHERE user_id=? AND id<? ORDER BY id DESC LIMIT ?
                """, (row, index) -> new Entry(row.getString(1), row.getString(2), row.getLong(3),
                        row.getString(4), row.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                userId, before == null ? Long.MAX_VALUE : before, PAGE_SIZE + 1);
        var items = entries.size() > PAGE_SIZE ? List.copyOf(entries.subList(0, PAGE_SIZE)) : List.copyOf(entries);
        return new Page(balance, items, entries.size() > PAGE_SIZE ? items.get(PAGE_SIZE - 1).id() : null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addCheckIn(long userId, String key, String reason)
    {
        append(userId, userBalance(userId, true), "CHECK_IN", CHECK_IN_POINTS, reason, key, null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void removeCheckIn(long userId, String key, String reason)
    {
        long existing = userBalance(userId, true);
        // Historical videos have no credit to reverse. A republished node starts a new credit.
        var lastCredit = jdbc.queryForList("""
                SELECT delta FROM suki_points_entry WHERE user_id=? AND check_in_key=? ORDER BY id DESC LIMIT 1
                """, Long.class, userId, key);
        if (!lastCredit.isEmpty() && lastCredit.get(0) > 0)
        {
            append(userId, existing, "CHECK_IN_REMOVED", -lastCredit.get(0), reason, key, null, null);
        }
    }

    @Transactional
    public Balance grant(long userId, long adminId, Integer amount, String rawReason, String requestId)
    {
        String note = rawReason == null ? "" : rawReason.strip();
        if (amount == null || amount <= 0 || note.codePointCount(0, note.length()) > 200
                || !Validators.isUuid(requestId)) throw invalid("积分必须是正整数，发放理由最多 200 字");
        String reason = note.isEmpty() ? "后台发放" : note;

        long existing = userBalance(userId, true);
        var prior = jdbc.query("""
                SELECT admin_id, delta, reason FROM suki_points_entry WHERE user_id=? AND request_id=?
                """, (row, index) -> new Grant(row.getLong(1), row.getLong(2), row.getString(3)), userId, requestId);
        if (!prior.isEmpty())
        {
            if (!prior.get(0).equals(new Grant(adminId, amount.longValue(), reason)))
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.INVALID_REQUEST, "发放请求已使用，请重新发起");
            return new Balance(existing);
        }
        return new Balance(append(userId, existing, "ADMIN_GRANT", amount.longValue(), reason, null, adminId, requestId));
    }

    private long userBalance(long userId, boolean locked)
    {
        return jdbc.query("SELECT points FROM suki_user WHERE user_id=?" + (locked ? " FOR UPDATE" : ""),
                (row, index) -> row.getLong(1), userId).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.INVALID_REQUEST, "用户不存在"));
    }

    private long append(long userId, long existing, String kind, long delta, String reason, String key,
            Long adminId, String requestId)
    {
        if (delta > 0 && existing > Long.MAX_VALUE - delta) throw invalid("积分超过允许的余额上限");
        long balance = existing + delta;
        if (balance < 0) throw new IllegalStateException("积分余额与流水不一致");
        jdbc.update("""
                INSERT INTO suki_points_entry (user_id, kind, delta, reason, check_in_key, admin_id, request_id, created_at)
                VALUES (?,?,?,?,?,?,?,?)
                """, userId, kind, delta, reason, key, adminId, requestId, LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("UPDATE suki_user SET points=? WHERE user_id=?", balance, userId);
        return balance;
    }

    private static ApiException invalid(String message)
    {
        return Validators.badRequest(ApiErrorCode.INVALID_REQUEST, message);
    }
}
