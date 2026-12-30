package com.suki.server.module.health.service.impl;

import com.suki.server.module.health.mapper.HealthMapper;
import com.suki.server.module.health.service.HealthService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/**
 * 健康检查实现。
 */
@Service
@RequiredArgsConstructor
public class HealthServiceImpl implements HealthService
{
    private final HealthMapper healthMapper;

    @Override
    public boolean databaseReachable()
    {
        try
        {
            return Integer.valueOf(1).equals(healthMapper.ping());
        }
        catch (DataAccessException ignored)
        {
            return false;
        }
    }
}