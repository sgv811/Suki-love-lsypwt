package com.suki.server.framework.web;

import com.suki.server.common.api.ErrorResponse;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.framework.storage.StorageException;
import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.connector.ClientAbortException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 全局异常到 {code,message} 响应的映射。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler
{
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> apiError(ApiException error)
    {
        return response(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler({ HttpMessageNotReadableException.class, MissingRequestValueException.class,
            MethodArgumentTypeMismatchException.class })
    ResponseEntity<ErrorResponse> invalidRequest()
    {
        return response(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_REQUEST, ApiMessages.INVALID_REQUEST);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> uploadTooLarge()
    {
        return response(HttpStatus.PAYLOAD_TOO_LARGE, ApiErrorCode.INVALID_REQUEST, "上传文件超过大小限制");
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorResponse> storageUnavailable(DataAccessException error)
    {
        log.warn("Suki database unavailable: {}", error.getClass().getSimpleName());
        return response(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.SERVICE_UNAVAILABLE,
                ApiMessages.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(StorageException.class)
    ResponseEntity<ErrorResponse> storageError(StorageException error)
    {
        return switch (error.error())
        {
            case NOT_FOUND -> response(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_NOT_FOUND, error.getMessage());
            case NOT_CONFIGURED -> response(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.MEDIA_UNAVAILABLE,
                    error.getMessage());
            case BAD_GATEWAY -> response(HttpStatus.BAD_GATEWAY, ApiErrorCode.OSS_UNAVAILABLE, error.getMessage());
        };
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorResponse> unsupportedMedia()
    {
        return response(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ApiErrorCode.INVALID_VIDEO, ApiMessages.INVALID_REQUEST);
    }

    @ExceptionHandler({ ClientAbortException.class, AsyncRequestNotUsableException.class })
    void clientAbort(Exception ignored)
    {
        log.debug("客户端中断了媒体传输");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception error)
    {
        log.error("Suki 未处理异常", error);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, ApiErrorCode.SERVICE_UNAVAILABLE,
                ApiMessages.SERVICE_UNAVAILABLE);
    }

    private static ResponseEntity<ErrorResponse> response(HttpStatus status, String code, String message)
    {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore()).body(new ErrorResponse(code, message));
    }
}
