package com.suki.server.module.identity.facade.impl;

import com.suki.server.module.identity.entity.SukiUser;
import com.suki.server.module.identity.facade.UserDirectory;
import com.suki.server.module.identity.mapper.SukiUserMapper;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 用户展示信息查询实现。
 */
@Component
@RequiredArgsConstructor
public class UserDirectoryImpl implements UserDirectory
{
    private final SukiUserMapper userMapper;

    @Override
    public Map<Long, String> nicknames(Collection<Long> userIds)
    {
        if (userIds == null || userIds.isEmpty())
        {
            return Map.of();
        }
        return userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SukiUser::getUserId, SukiUser::getNickname, (first, second) -> first));
    }
}