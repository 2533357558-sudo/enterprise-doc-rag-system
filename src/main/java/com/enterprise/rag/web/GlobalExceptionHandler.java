package com.enterprise.rag.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一异常转 JSON:参数/格式错误 → 400,服务异常 → 500。
 * 前端直接展示 error 字段,避免默认错误页。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> badRequest(IllegalArgumentException e) {
        return Map.of("error", e.getMessage() == null ? "请求参数错误" : e.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, String> serverError(IllegalStateException e) {
        return Map.of("error", e.getMessage() == null ? "服务异常" : e.getMessage());
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> unsupported(UnsupportedOperationException e) {
        return Map.of("error", e.getMessage() == null ? "不支持的操作" : e.getMessage());
    }

    /** 限流:返回 429 */
    @ExceptionHandler(com.enterprise.rag.tenant.RateLimitService.RateLimitedException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public Map<String, String> rateLimited(Exception e) {
        return Map.of("error", e.getMessage() == null ? "请求过于频繁" : e.getMessage());
    }

    /** 兜底:其余异常带根因信息返回,前端不再只看到无意义的 500 页面 */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, String> fallback(Exception e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String msg = root.getMessage() == null ? e.getClass().getSimpleName() : root.getMessage();
        return Map.of("error", "服务器处理失败: " + msg);
    }
}
