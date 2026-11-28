package com.enterprise.rag.eval;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
 * 半自动出题:从 ES 真实块采样 → LLM 生成"问题+参考答案" → 程序化过滤 → 人工筛选。
 * 生成模型 qwen-max(质量优先);过滤规则:题长/答长、问题不得照抄原文(公共子串 ≥12 字拒绝)。
 */
@Service
public class TestSetGenerator {

    private static final Logger log = LoggerFactory.getLogger(TestSetGenerator.class);
    private static final int MAX_COPY_LEN = 12;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final EsChunkRepository repo;
    private final ChatModel chatModel;

    public TestSetGenerator(EsChunkRepository repo, ChatModel chatModel) {
        this.repo = repo;
        this.chatModel = chatModel;
    }

    public List<EvalQuestion> generate(int factual, int multiDoc, int summary) {
        List<EvalQuestion> out = new ArrayList<>();
        out.addAll(generateType("factual", factual));
        out.addAll(generateType("multi_doc", multiDoc));
        out.addAll(generateType("summary", summary));
        return out;
    }

    private List<EvalQuestion> generateType(String type, int count) {
        List<EvalQuestion> out = new ArrayList<>();
        int attempts = 0;
        int maxAttempts = count * 3;
        while (out.size() < count && attempts < maxAttempts) {
            attempts++;
            try {
                List<SearchHit> source = pickSource(type);
                if (source.isEmpty()) {
                    continue;
                }
                String raw = callQwenMax(buildGenPrompt(type, source));
                EvalQuestion q = parse(raw, type, source);
                if (q != null && passesFilters(q, source)) {
                    out.add(q);
                }
            } catch (Exception e) {
                log.warn("出题失败(type={}): {}", type, e.getMessage());
            }
        }
        log.info("出题完成 type={}: {}/{}", type, out.size(), count);
        return out;
    }

    /** 采样来源块:factual=单块;multi_doc=两份不同文档各一块;summary=单文档全部块。 */
    private List<SearchHit> pickSource(String type) throws Exception {
        List<SearchHit> all = repo.listChunks(500);
        if (all.isEmpty()) {
            return List.of();
        }
        Collections.shuffle(all);
        return switch (type) {
            case "factual" -> List.of(all.get(0));
            case "multi_doc" -> {
                SearchHit first = all.get(0);
                var second = all.stream().filter(h -> !h.docId().equals(first.docId())).findFirst();
                yield second.map(h -> List.of(first, h)).orElse(List.of());
            }
            case "summary" -> {
                var chunks = repo.chunksByDoc(all.get(0).docId(), 50);
                yield chunks.size() > 15 ? chunks.subList(0, 15) : chunks;
            }
            default -> List.of();
        };
    }

    private String buildGenPrompt(String type, List<SearchHit> source) {
        StringBuilder sb = new StringBuilder("""
                你是企业文档评测集出题专家。请基于下方【文档片段】设计一道测试题,并给出参考答案。
                硬性要求:
                1. 输出严格 JSON 格式,不要任何多余文字: {"question": "...", "answer": "..."}
                2. 问题不能照抄片段原句,必须用自己的话组织;
                3. 参考答案必须完全依据片段内容,明确、无歧义,禁止引入外部知识;
                """);
        switch (type) {
            case "factual" -> sb.append("4. 题目类型:条款/事实查找——提问片段中某个具体事实、规定或数据;\n");
            case "multi_doc" -> sb.append("4. 题目类型:跨文档综合——问题的答案必须同时用到两个片段的证据才能完整回答;\n");
            case "summary" -> sb.append("4. 题目类型:长文档总结——针对片段所属文档的整体内容提问,答案需要归纳概括;\n");
            default -> sb.append("4. 题目类型:事实查找;\n");
        }
        sb.append("\n【文档片段】\n");
        for (int i = 0; i < source.size(); i++) {
            SearchHit h = source.get(i);
            sb.append("[片段").append(i + 1).append("] 《").append(h.docName()).append('》');
            if (h.page() != null) {
                sb.append(" 第").append(h.page()).append("页");
            }
            sb.append('\n').append(h.text()).append("\n\n");
        }
        return sb.toString();
    }

    private Prompt withMax(String text) {
        return new Prompt(text, DashScopeChatOptions.builder()
                .model("qwen-max").temperature(0.7).build());
    }

    /** 按请求用 qwen-max 调用并取纯文本输出。 */
    private String callQwenMax(String promptText) {
        var resp = chatModel.call(withMax(promptText));
        if (resp == null || resp.getResult() == null || resp.getResult().getOutput() == null) {
            throw new IllegalStateException("模型返回为空");
        }
        String text = resp.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("模型返回空文本");
        }
        return text;
    }

    EvalQuestion parse(String raw, String type, List<SearchHit> source) {
        try {
            String json = extractJson(raw);
            JsonNode node = MAPPER.readTree(json);
            String question = node.path("question").asText().trim();
            String answer = node.path("answer").asText().trim();
            if (question.isEmpty() || answer.isEmpty()) {
                return null;
            }
            List<String> goldenIds = source.stream().map(SearchHit::chunkId).toList();
            Set<String> docNames = new LinkedHashSet<>();
            source.forEach(h -> docNames.add(h.docName()));
            return new EvalQuestion(type + "-" + UUID.randomUUID().toString().substring(0, 8),
                    type, question, answer, goldenIds, String.join("; ", docNames));
        } catch (Exception e) {
            log.warn("出题输出解析失败: {}", e.getMessage());
            return null;
        }
    }

    /** 提取模型输出中的 JSON(容忍 markdown 代码块包裹)。 */
    private String extractJson(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return raw.substring(start, end + 1);
        }
        throw new IllegalArgumentException("输出中无 JSON");
    }

    boolean passesFilters(EvalQuestion q, List<SearchHit> source) {
        if (q.question.length() < 8 || q.question.length() > 100) {
            return false;
        }
        if (q.answer.length() < 10) {
            return false;
        }
        // 问题不得照抄原文(与任一片段的最长公共子串 ≥ 12 字即拒绝)
        for (SearchHit h : source) {
            if (longestCommonSubstring(q.question, h.text()).length() >= MAX_COPY_LEN) {
                return false;
            }
        }
        return true;
    }

    String longestCommonSubstring(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        int maxLen = 0;
        int end = 0;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                if (a.charAt(i - 1) == b.charAt(j - 1)) {
                    dp[i][j] = dp[i - 1][j - 1] + 1;
                    if (dp[i][j] > maxLen) {
                        maxLen = dp[i][j];
                        end = i;
                    }
                }
            }
        }
        return a.substring(end - maxLen, end);
    }
}
