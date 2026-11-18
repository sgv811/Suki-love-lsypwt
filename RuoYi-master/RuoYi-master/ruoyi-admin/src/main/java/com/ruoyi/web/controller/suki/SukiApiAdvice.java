package com.ruoyi.web.controller.suki;

import com.ruoyi.web.controller.media.SukiVideoStorage.VideoError;
import com.ruoyi.web.controller.suki.SukiAppController.ErrorBody;
import io.lettuce.core.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = { SukiAppController.class, SukiLogController.class })
class SukiApiAdvice
{
    private static final Logger LOG = LoggerFactory.getLogger(SukiApiAdvice.class);

    @ExceptionHandler(SukiApiException.class)
    ResponseEntity<ErrorBody> apiError(SukiApiException error)
    {
        return response(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler({ HttpMessageNotReadableException.class, MissingRequestValueException.class,
            MethodArgumentTypeMismatchException.class })
    ResponseEntity<ErrorBody> invalidRequest()
    {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请求体或参数格式错误");
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorBody> storageUnavailable(DataAccessException error)
    {
        LOG.warn("Suki App storage unavailable: {}", error.getClass().getSimpleName());
        if (error instanceof RedisConnectionFailureException || error.contains(RedisException.class))
        {
            return response(HttpStatus.SERVICE_UNAVAILABLE, "REDIS_UNAVAILABLE", "后端已连接，Redis 暂不可用，请稍后重试");
        }
        return response(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "服务暂不可用，请稍后重试");
    }

    @ExceptionHandler(VideoError.class)
    ResponseEntity<ErrorBody> videoError(VideoError error)
    {
        String code = switch (error.status())
        {
            case BAD_GATEWAY -> "OSS_UNAVAILABLE";
            case SERVICE_UNAVAILABLE -> "MEDIA_UNAVAILABLE";
            case NOT_FOUND -> "MEDIA_NOT_FOUND";
            default -> "INVALID_VIDEO";
        };
        return response(error.status(), code, error.getMessage());
    }

    private static ResponseEntity<ErrorBody> response(HttpStatus status, String code, String message)
    {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ErrorBody(code, message));
    }
}
