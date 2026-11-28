package com.enterprise.rag.eval;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.enterprise.rag.es.EsChunkRepository;
import com.enterprise.rag.retrieval.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 候选测试集质检(qwen-max 初筛):逐题对照原文,按用户两条标准打分:
 * 1. 参考答案必须在原文中有明确依据、无歧义;
 * 2. 答案不得过于零散/主观总结性过强。
 * 结果写入 drop + screenReason,供人工复核后定稿。
 */
@Service
public class ScreeningService {

    private static final Logger log = LoggerFactory.getLogger(ScreeningService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final EsChunkRepository repo;
    private final ChatModel chatModel;

    public ScreeningService(EsChunkRepository repo, ChatModel chatModel) {
        this.repo = repo;
        this.chatModel = chatModel;
    }

    public List<EvalQuestion> screen(List<EvalQuestion> candidates) {
        int kept = 0;
        for (EvalQuestion q : candidates) {
            try {
                List<SearchHit> sources = repo.getChunksByIds(q.goldenChunkIds);
                String raw = callQwenMax(buildScreenPrompt(q, sources));
                JsonNode node = MAPPER.readTree(extractJson(raw));
                int keep = node.path("keep").asInt(1);
                String reason = node.path("reason").asText("").trim();
                q.drop = keep != 1;
                q.screenReason = reason;
                if (!q.drop) {
                    kept++;
                }
            } catch (Exception e) {
                log.warn("质检失败 {}: {}", q.id, e.getMessage());
                q.drop = true;
                q.screenReason = "质检失败: " + e.getMessage();
            }
        }
        log.info("初筛完成: 保留 {} / 剔除 {}", kept, candidates.size() - kept);
        return candidates;
    }

    String buildScreenPrompt(EvalQuestion q, List<SearchHit> sources) {
        StringBuilder sb = new StringBuilder("""
                你是企业文档评测集质检员。请依据两条标准审查以下候选测试题:
                标准1(依据性):参考答案必须能在【文档片段】中找到明确依据,且答案无歧义;
                标准2(实用性):答案不能过于零散、泛泛而谈或主观总结性过强(如"视情况而定"、"多方面因素"这类没有实质信息支撑的答案)。

                输出严格 JSON,不要任何多余文字: {"keep": 0或1, "reason": "一句话理由"}
                keep=1 表示两条标准都通过;任一条不通过则 keep=0。

                【题目】
                """).append(q.question).append("\n\n【参考答案】\n").append(q.answer)
                .append("\n\n【文档片段】\n");
        for (int i = 0; i < sources.size(); i++) {
            SearchHit h = sources.get(i);
            sb.append("[片段").append(i + 1).append("] 《").append(h.docName()).append('》')
                    .append('\n').append(h.text()).append("\n\n");
        }
        return sb.toString();
    }

    private String callQwenMax(String text) {
        var resp = chatModel.call(new Prompt(text, DashScopeChatOptions.builder()
                .model("qwen-max").temperature(0.0).build()));
        String out = resp.getResult().getOutput().getText();
        if (out == null || out.isBlank()) {
            throw new IllegalStateException("质检返回空文本");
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
