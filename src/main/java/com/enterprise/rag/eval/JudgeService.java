package com.enterprise.rag.eval;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.enterprise.rag.chat.Answer;
import com.enterprise.rag.retrieval.SearchHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * LLM-judge(裁判模型 qwen-max,与被评模型 qwen-plus 跨规格,缓解同家族自评高估):
 * - correctness:模型答案与参考答案实质一致(允许表述差异);
 * - faithfulness:模型答案每个关键陈述都能在检索到的文档片段中找到依据,无编造;
 * 二元判定 + 代码聚合(不做 1-5 量表,避免量表漂移;分数只作回归检测,验收以人工抽检校准)。
 */
@Service
public class JudgeService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ChatModel chatModel;

    public JudgeService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public record Verdict(int correctness, int faithfulness, String reason) {
    }

    public Verdict judge(EvalQuestion q, Answer answer) {
        String raw = callQwenMax(buildJudgePrompt(q, answer));
        try {
            JsonNode node = MAPPER.readTree(extractJson(raw));
            int correctness = node.path("correctness").asInt(-1);
            int faithfulness = node.path("faithfulness").asInt(-1);
            String reason = node.path("reason").asText("").trim();
            if (correctness < 0 || faithfulness < 0) {
                return new Verdict(0, 0, "裁判输出不可解析: " + raw.substring(0, Math.min(100, raw.length())));
            }
            return new Verdict(Math.min(correctness, 1), Math.min(faithfulness, 1), reason);
        } catch (Exception e) {
            return new Verdict(0, 0, "裁判解析失败: " + e.getMessage());
        }
    }

    String buildJudgePrompt(EvalQuestion q, Answer answer) {
        StringBuilder sb = new StringBuilder("""
                你是严格的评测裁判。请对以下问答进行二元评分,输出严格 JSON,不要任何多余文字:
                {"correctness": 0或1, "faithfulness": 0或1, "reason": "一句话理由"}

                评分标准:
                - correctness=1:模型答案与参考答案实质一致(允许表述差异),关键信息无错误、无遗漏;否则 0。
                - faithfulness=1:模型答案的每个关键陈述都能在【文档片段】中找到依据,没有编造或片段外内容;否则 0。

                【问题】
                """).append(q.question).append("\n\n【参考答案】\n").append(q.answer)
                .append("\n\n【模型答案】\n").append(answer.content() == null ? "(空)" : answer.content())
                .append("\n\n【文档片段】\n");
        for (int i = 0; i < answer.citations().size(); i++) {
            SearchHit h = answer.citations().get(i);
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
            throw new IllegalStateException("裁判返回空文本");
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
