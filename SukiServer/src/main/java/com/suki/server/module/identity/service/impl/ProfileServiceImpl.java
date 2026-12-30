package com.suki.server.module.identity.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.module.identity.dto.response.ProfileResponse;
import com.suki.server.module.identity.entity.SukiCouple;
import com.suki.server.module.identity.entity.SukiCoupleMember;
import com.suki.server.module.identity.entity.SukiUser;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.mapper.SukiCoupleMapper;
import com.suki.server.module.identity.mapper.SukiCoupleMemberMapper;
import com.suki.server.module.identity.mapper.SukiUserMapper;
import com.suki.server.module.identity.service.ProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账号资料查询实现，使用 MyBatis-Plus 完成三次单表查询。
 */
@Service
@RequiredArgsConstructor
public class ProfileServiceImpl implements ProfileService
{
    private final SukiUserMapper userMapper;
    private final SukiCoupleMemberMapper memberMapper;
    private final SukiCoupleMapper coupleMapper;

    @Override
    public ProfileResponse profile(long userId)
    {
        SukiUser user = userMapper.selectById(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1)
        {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.ACCOUNT_UNAVAILABLE,
                    ApiMessages.ACCOUNT_UNAVAILABLE);
        }
        SukiCoupleMember member = memberMapper.selectById(userId);
        SukiCouple couple = member == null ? null : coupleMapper.selectById(member.getCoupleId());
        return new ProfileResponse(user.getUserId(), user.getUsername(), user.getNickname(),
                member == null ? null : member.getCoupleId(),
                couple == null ? null : couple.getTimeZone());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActiveUser(long userId)
    {
        SukiUser user = userMapper.selectOne(new LambdaQueryWrapper<SukiUser>()
                .select(SukiUser::getStatus)
                .eq(SukiUser::getUserId, userId)
                .last("FOR UPDATE"));
        if (user == null || user.getStatus() == null || user.getStatus() != 1)
        {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.ACCOUNT_UNAVAILABLE,
                    ApiMessages.ACCOUNT_UNAVAILABLE);
        }
    }
}