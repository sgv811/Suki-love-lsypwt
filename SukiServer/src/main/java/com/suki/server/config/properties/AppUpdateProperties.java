package com.suki.server.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("suki.app-updates")
public record AppUpdateProperties(long publisherUserId, boolean allowAllAdmins)
{
    public boolean allowsAdminPublisher(long userId)
    {
        return allowAllAdmins || (publisherUserId > 0 && userId == publisherUserId);
    }
}
