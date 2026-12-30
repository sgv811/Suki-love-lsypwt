package com.suki.server.module.identity.service;

import com.suki.server.module.identity.dto.response.ProfileResponse;

/**
 * 账号资料查询。
 */
public interface ProfileService
{
    ProfileResponse profile(long userId);

    /**
     * 在当前事务内锁定账号行，并校验账号处于启用状态。
     */
    void lockActiveUser(long userId);
}