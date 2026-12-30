package com.suki.server;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 启动上下文并校验 Mapper XML 与关键 Bean，不依赖真实数据库连接。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SukiServerApplicationTests
{
    @Autowired
    private SqlSessionFactory sqlSessionFactory;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private MockMvc mvc;

    @Test
    void serverStatusRequiresAnAdminSession() throws Exception
    {
        mvc.perform(get("/api/admin/server-status")).andExpect(status().isUnauthorized());
    }

    @Test
    void savedAdminAvatarsRequireAnAdminSession() throws Exception
    {
        mvc.perform(get("/api/admin/avatars/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/avatars/thumbnails").contentType(MediaType.APPLICATION_JSON).content("[\"1\"]"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mapperXmlStatementsAreLoaded()
    {
        var configuration = sqlSessionFactory.getConfiguration();
        assertTrue(configuration.hasStatement(
                "com.suki.server.module.album.mapper.SukiAlbumObjectCleanupMapper.ensureQueued"));
        assertTrue(configuration.hasStatement(
                "com.suki.server.module.album.mapper.SukiAlbumObjectCleanupMapper.defer"));
    }

    @Test
    void albumExecutorBeanIsRegistered()
    {
        assertTrue(applicationContext.containsBean("albumThumbnailExecutor"));
    }
}
