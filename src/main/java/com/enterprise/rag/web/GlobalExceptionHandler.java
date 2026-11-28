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
}
