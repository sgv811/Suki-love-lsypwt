package com.suki.server.module.identity.facade;

/**
 * 已绑定情侣空间的用户上下文。
 */
public record CoupleContext(long userId, long coupleId)
{
}