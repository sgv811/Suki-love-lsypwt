package com.suki.server.common.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 统一响应构造，敏感数据响应不允许缓存。
 */
public final class Responses
{
    private Responses()
    {
    }

    public static <T> ResponseEntity<T> ok(T body)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public static ResponseEntity<Void> created()
    {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).build();
    }

    public static ResponseEntity<Void> noContent()
    {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}