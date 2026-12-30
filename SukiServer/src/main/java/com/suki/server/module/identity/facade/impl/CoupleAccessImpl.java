package com.suki.server.module.identity.facade.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.suki.server.module.identity.entity.SukiCouple;
import com.suki.server.module.identity.facade.CoupleAccess;
import com.suki.server.module.identity.mapper.SukiCoupleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 情侣空间访问实现。必须加入调用方事务，否则行锁会立即释放。
 */
@Component
@RequiredArgsConstructor
public class CoupleAccessImpl implements CoupleAccess
{
    private final SukiCoupleMapper coupleMapper;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockCouple(long coupleId)
    {
        coupleMapper.selectOne(new LambdaQueryWrapper<SukiCouple>()
                .select(SukiCouple::getCoupleId)
                .eq(SukiCouple::getCoupleId, coupleId)
                .last("FOR UPDATE"));
    }
}