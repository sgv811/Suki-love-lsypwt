package com.suki.server.module.identity.facade;

import java.util.Collection;
import java.util.Map;

/**
 * 用户展示信息查询端口，供其他模块读取上传者昵称。
 */
public interface UserDirectory
{
    Map<Long, String> nicknames(Collection<Long> userIds);
}