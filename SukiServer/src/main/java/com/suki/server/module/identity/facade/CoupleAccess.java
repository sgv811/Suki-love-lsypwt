package com.suki.server.module.identity.facade;

/**
 * 情侣空间访问端口，供相册模块锁定空间行。
 */
public interface CoupleAccess
{
    void lockCouple(long coupleId);
}