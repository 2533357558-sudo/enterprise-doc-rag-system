package com.enterprise.rag.eval;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 金块重映射:索引重建/分块策略调整后,块 id 会变化。
 * 对每题:向量召回 top-10 候选 → qwen-max 判定哪些候选包含参考答案的原文依据 → 更新 goldenChunkIds。
 * 依据不存在的弱题会被标记 drop(供替换)。
 */
@Service
public class GoldenRemapper {

    private static final Logger log = LoggerFactory.getLogger(GoldenRemapper.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HybridSearchService searchService;
    private final ChatModel chatModel;

    public GoldenRemapper(HybridSearchService searchService, ChatModel chatModel) {
        this.searchService = searchService;
        this.chatModel = chatModel;
    }

    public List<EvalQuestion> remap(List<EvalQuestion> questions) {
        for (EvalQuestion q : questions) {
            if (q.drop) {
                continue;
            }
            try {
                List<SearchHit> candidates = searchService.searchVectorOnly(q.question, 10);
                String raw = callQwenMax(buildRemapPrompt(q, candidates));
                JsonNode node = MAPPER.readTree(extractJson(raw));
                List<String> newGolden = new ArrayList<>();
                for (JsonNode idx : node.path("indices")) {
                    int i = idx.asInt(-1);
                    if (i >= 0 && i < candidates.size()) {
                        newGolden.add(candidates.get(i).chunkId());
                    }
                }
                if (newGolden.isEmpty()) {
                    q.drop = true;
                    q.screenReason = "重映射未找到参考答案的依据块(弱题,建议替换)";
                } else {
                    q.goldenChunkIds = newGolden;
                }
            } catch (Exception e) {
                log.warn("重映射失败 {}: {}", q.id, e.getMessage());
                q.screenReason = "重映射失败: " + e.getMessage();
            }
        }
        return questions;
    }

    String buildRemapPrompt(EvalQuestion q, List<SearchHit> candidates) {
        StringBuilder sb = new StringBuilder("""
                你是测试集金块标注员。给定【问题】【参考答案】和【候选片段】(从 0 开始编号),
                请找出所有包含参考答案原文依据的片段。
                输出严格 JSON,不要任何多余文字: {"indices": [编号列表]}
                若没有任何片段包含依据,输出 {"indices": []}。

                【问题】
                """).append(q.question).append("\n\n【参考答案】\n").append(q.answer)
                .append("\n\n【候选片段】\n");
        for (int i = 0; i < candidates.size(); i++) {
            SearchHit h = candidates.get(i);
            sb.append('[').append(i).append("] 《").append(h.docName()).append('》')
                    .append('\n').append(h.text()).append("\n\n");
        }
        return sb.toString();
    }

    private String callQwenMax(String text) {
        var resp = chatModel.call(new Prompt(text, DashScopeChatOptions.builder()
                .model("qwen-max").temperature(0.0).build()));
        String out = resp.getResult().getOutput().getText();
        if (out == null || out.isBlank()) {
            throw new IllegalStateException("重映射返回空文本");
        }
        return out;
    }

    private String extractJson(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return raw.substring(start, end + 1);
        }
        throw new IllegalArgumentException("输出中无 JSON");
    }
}
