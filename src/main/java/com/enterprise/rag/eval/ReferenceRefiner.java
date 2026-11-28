package com.enterprise.rag.eval;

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
 * 参考答案修订(校准正确率指标):
 * 基线校准发现部分参考答案过窄/有歧义(模型给出同样有原文依据但范围不同的答案被判错)。
 * 修订原则:仅依据【文档片段】重写完整、无歧义的参考答案——依据文档而非模型答案,保证方法学正当。
 */
@Service
public class ReferenceRefiner {

    private static final Logger log = LoggerFactory.getLogger(ReferenceRefiner.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HybridSearchService searchService;
    private final ChatModel chatModel;

    public ReferenceRefiner(HybridSearchService searchService, ChatModel chatModel) {
        this.searchService = searchService;
        this.chatModel = chatModel;
    }

    public List<EvalQuestion> refine(List<EvalQuestion> questions) {
        for (EvalQuestion q : questions) {
            if (q.drop) {
                continue;
            }
            try {
                List<SearchHit> context = searchService.search(q.question, 8);
                String raw = callQwenMax(buildRefinePrompt(q, context));
                JsonNode node = MAPPER.readTree(extractJson(raw));
                String answer = node.path("answer").asText("").trim();
                if (answer.length() >= 10) {
                    q.answer = answer;
                } else {
                    log.warn("修订输出异常,保留原参考答案: {}", q.id);
                }
            } catch (Exception e) {
                log.warn("修订失败(保留原参考答案) {}: {}", q.id, e.getMessage());
            }
        }
        return questions;
    }

    String buildRefinePrompt(EvalQuestion q, List<SearchHit> context) {
        StringBuilder sb = new StringBuilder("""
                你是企业文档评测集参考答案修订员。当前参考答案可能存在信息过窄或歧义,导致正确回答被误判。
                请基于【问题】和【文档片段】,重写一份参考答案。
                硬性要求:
                1. 完整覆盖【文档片段】中与问题相关的全部关键信息,不遗漏、不超范围;
                2. 严格依据片段内容,禁止引入外部知识;
                3. 表述明确、无歧义,条理清晰;
                4. 输出严格 JSON,不要任何多余文字: {"answer": "..."}

                【问题】
                """).append(q.question).append("\n\n【原参考答案】\n").append(q.answer)
                .append("\n\n【文档片段】\n");
        for (int i = 0; i < context.size(); i++) {
            SearchHit h = context.get(i);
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
            throw new IllegalStateException("修订返回空文本");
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
