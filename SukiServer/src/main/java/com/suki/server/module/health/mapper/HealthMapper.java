package com.suki.server.module.health.mapper;

import org.apache.ibatis.annotations.Select;

/**
 * 健康检查探针。
 */
public interface HealthMapper
{
    @Select("SELECT 1")
    Integer ping();
}