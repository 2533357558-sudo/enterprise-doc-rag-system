package com.enterprise.rag.web;

import java.io.IOException;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.enterprise.rag.chat.Answer;
import com.enterprise.rag.chat.ChatService;
import com.enterprise.rag.tenant.RateLimitService;
import com.enterprise.rag.tenant.TenantResolver;

/**
 * 问答 API(M4):
 * - GET /api/chat/stream?q=xxx → 标准 SSE:delta 事件(增量)+ done(完整答案+引用)+ error(异常中断);
 * - POST /api/chat {"q":"xxx"} → 阻塞式 JSON(评测工具用)。
 */
@RestController
public class ChatController {

    private static final long SSE_TIMEOUT_MS = 300_000L;

    private final ChatService chatService;
    private final RateLimitService rateLimitService;

    public ChatController(ChatService chatService, RateLimitService rateLimitService) {
        this.chatService = chatService;
        this.rateLimitService = rateLimitService;
    }

    @GetMapping(value = "/api/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestParam("q") String query,
                                 @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
                                 @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        String tenantId = TenantResolver.resolve(vid, vidParam);
        if (!rateLimitService.allow(tenantId)) {
            throw new RateLimitService.RateLimitedException("请求过于频繁,请稍后再试");
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onTimeout(emitter::complete);
        emitter.onError(t -> emitter.complete());
        try {
            Answer answer = chatService.stream(query, delta -> {
                try {
                    emitter.send(SseEmitter.event()
                            .name("delta")
                            .data(Map.of("content", delta), MediaType.APPLICATION_JSON));
                } catch (IOException e) {
                    throw new IllegalStateException("SSE 通道已断开", e);
                }
            }, tenantId);
            emitter.send(SseEmitter.event()
                    .name("done")
                    .data(Map.of("content", answer.content(), "citations", answer.citations()),
                            MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (Exception e) {
            // 异常中断保护:先发 error 事件告知前端,再正常关闭通道
            try {
                emitter.send(SseEmitter.event()
                        .name("error")
                        .data(Map.of("message", e.getMessage() == null ? "服务异常" : e.getMessage()),
                                MediaType.APPLICATION_JSON));
            } catch (IOException ignored) {
                // 通道已不可写,直接关闭
            }
            emitter.complete();
        }
        return emitter;
    }

    @PostMapping("/api/chat")
    public Answer chat(@RequestBody Map<String, String> body,
                       @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
                       @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) {
        String query = body.get("q");
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        String tenantId = TenantResolver.resolve(vid, vidParam);
        if (!rateLimitService.allow(tenantId)) {
            throw new RateLimitService.RateLimitedException("请求过于频繁,请稍后再试");
        }
        return chatService.answer(query, tenantId);
    }
}
