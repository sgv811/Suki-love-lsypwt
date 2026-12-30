package com.suki.server.module.health.service;

/**
 * 服务健康检查。
 */
public interface HealthService
{
    boolean databaseReachable();
}