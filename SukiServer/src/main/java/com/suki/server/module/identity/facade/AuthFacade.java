package com.suki.server.module.identity.facade;

/**
 * 从 Authorization 头解析当前用户，并对其他模块暴露最小上下文。
 */
public interface AuthFacade
{
    long userId(String authorization);

    AuthContext requireUser(String authorization);

    CoupleContext requireCouple(String authorization);
}