package com.suki.server;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Suki 恋爱记录 App 后端启动类。
 */
@SpringBootApplication
@MapperScan({
        "com.suki.server.module.identity.mapper",
        "com.suki.server.module.sukilog.mapper",
        "com.suki.server.module.album.mapper",
        "com.suki.server.module.health.mapper"
})
@ConfigurationPropertiesScan
@EnableScheduling
public class SukiServerApplication
{
    public static void main(String[] args)
    {
        SpringApplication.run(SukiServerApplication.class, args);
    }
}