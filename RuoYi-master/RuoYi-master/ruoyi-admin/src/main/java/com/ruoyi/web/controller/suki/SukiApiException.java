package com.ruoyi.web.controller.suki;

import org.springframework.http.HttpStatus;

final class SukiApiException extends RuntimeException
{
    private final HttpStatus status;
    private final String code;

    SukiApiException(HttpStatus status, String code, String message)
    {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status()
    {
        return status;
    }

    String code()
    {
        return code;
    }
}
