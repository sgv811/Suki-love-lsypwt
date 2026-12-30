package com.suki.server.config;

import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * JSON 时间格式配置，保证 LocalDate 输出 YYYY-MM-DD、Instant 输出 ISO-8601 字符串。
 */
@Configuration
public class JacksonConfig
{
    @Bean
    Jackson2ObjectMapperBuilderCustomizer sukiJacksonCustomizer()
    {
        return builder -> builder.featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .serializerByType(Instant.class, new InstantKeepingUtcSerializer())
                .serializerByType(LocalDate.class, new LocalDateIsoSerializer());
    }

    /**
     * 使用 ISO-8601 输出并保留 UTC 时区后缀。
     */
    static final class InstantKeepingUtcSerializer extends com.fasterxml.jackson.databind.ser.std.StdSerializer<Instant>
    {
        InstantKeepingUtcSerializer()
        {
            super(Instant.class);
        }

        @Override
        public void serialize(Instant value, com.fasterxml.jackson.core.JsonGenerator generator,
                com.fasterxml.jackson.databind.SerializerProvider provider) throws java.io.IOException
        {
            generator.writeString(value.atOffset(ZoneOffset.UTC).toInstant().toString());
        }
    }

    /**
     * 只输出日期部分，固定格式 YYYY-MM-DD。
     */
    static final class LocalDateIsoSerializer extends com.fasterxml.jackson.databind.ser.std.StdSerializer<LocalDate>
    {
        LocalDateIsoSerializer()
        {
            super(LocalDate.class);
        }

        @Override
        public void serialize(LocalDate value, com.fasterxml.jackson.core.JsonGenerator generator,
                com.fasterxml.jackson.databind.SerializerProvider provider) throws java.io.IOException
        {
            generator.writeString(value.toString());
        }
    }
}