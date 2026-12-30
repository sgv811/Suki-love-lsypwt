package com.suki.server.module.identity.facade;

/**
 * 已认证用户上下文，coupleId 可为空。
 */
public record AuthContext(long userId, Long coupleId)
{
}