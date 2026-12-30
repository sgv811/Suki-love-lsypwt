package com.suki.server.module.identity.service;

import com.suki.server.module.identity.dto.response.InviteResponse;
import com.suki.server.module.identity.dto.response.ProfileResponse;

/**
 * 情侣空间邀请与绑定。
 */
public interface CoupleService
{
    InviteResponse createInvite(long userId, String code);

    ProfileResponse acceptInvite(long userId, String code);
}