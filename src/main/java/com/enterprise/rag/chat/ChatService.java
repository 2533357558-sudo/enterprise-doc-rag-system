package com.enterprise.rag.chat;

import java.util.List;
import java.util.function.Consumer;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;
import com.enterprise.rag.tenant.SpaceService;

/**
 * 问答链路:检索 → 编号引用注入 Prompt → 调用 LLM(流式/阻塞两种)。
 * 幻觉约束是系统提示的硬规则:结论必须带引用编号、禁止引用外内容、无依据必须明说。
 */
@Service
public class ChatService {

    /** 注入 Prompt 的检索片段数(编号 [1]..[5]) */
    public static final int PROMPT_HITS = 5;

    private static final String SYSTEM_PROMPT = """
            你是企业文档智能问答助手。请严格依据下方【文档片段】回答用户问题。

            必须遵守:
            1. 只依据【文档片段】内容作答,不得引入任何外部知识或个人推测;
            2. 输出格式(句子级引用):每个结论单独成句,句尾紧跟引用编号,
               如"员工请假需填写请假单并经总经理核准[1]。";每个结论只标注最相关的 1~2 个编号;
            3. 禁止编造引用编号,编号必须对应【文档片段】中真实包含该内容的片段;
               禁止为编号未覆盖的内容标注编号;
            4. 若文档片段中没有足够依据,必须明确回答"未在文档中找到相关依据",不得猜测或拼凑;
            5. 回答使用中文,简洁、准确、条理清晰。
            """;

    private final HybridSearchService retrieval;
    private final ChatModel chatModel;
    private final SpaceService spaceService;

    public ChatService(HybridSearchService retrieval, ChatModel chatModel, SpaceService spaceService) {
        this.retrieval = retrieval;
        this.chatModel = chatModel;
        this.spaceService = spaceService;
    }

    /** 检索为空的固定拒答文案(不调用模型,杜绝空库幻觉)。 */
    public static final String NO_EVIDENCE = "未在文档中找到相关依据。(文档库为空或没有相关内容,请先上传文档)";

    /** 阻塞式问答(评测用,无租户过滤)。 */
    public Answer answer(String query) {
        return answer(query, null);
    }

    /** 阻塞式问答(tenantId 非空时基于该访客可见范围:自己+共享空间成员)。 */
    public Answer answer(String query, String tenantId) {
        List<SearchHit> hits = retrieval.search(query, PROMPT_HITS, scopeOf(tenantId));
        if (hits.isEmpty()) {
            return new Answer(NO_EVIDENCE, List.of());
        }
        String content = chatModel.call(buildPrompt(query, hits));
        return new Answer(content == null ? "" : content, hits);
    }

    /** 流式问答(SSE 用):边生成边回调 delta,完成后返回完整答案与引用。 */
    public Answer stream(String query, Consumer<String> onDelta, String tenantId) {
        List<SearchHit> hits = retrieval.search(query, PROMPT_HITS, scopeOf(tenantId));
        if (hits.isEmpty()) {
            onDelta.accept(NO_EVIDENCE);
            return new Answer(NO_EVIDENCE, List.of());
        }
        StringBuilder content = new StringBuilder();
        try {
            var flux = chatModel.stream(new Prompt(buildPrompt(query, hits)));
            flux.toStream().forEach(resp -> {
                String delta = textOf(resp);
                if (delta != null && !delta.isBlank()) {
                    content.append(delta);
                    onDelta.accept(delta);
                }
            });
        } catch (RuntimeException e) {
            // 流式中断保护:已产出的内容不丢弃,异常向上抛给 SSE 层发 error 事件
            throw new IllegalStateException("模型流式调用中断: " + e.getMessage(), e);
        }
        return new Answer(content.toString(), hits);
    }

    /** 访客可见范围(自己+共享空间成员);tenantId 为 null(评测)时返回 null 表示不限。 */
    private List<String> scopeOf(String tenantId) {
        try {
            return spaceService.scope(tenantId);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("共享空间信息读取失败(ES 是否在运行?)", e);
        }
    }

    /** 组装带编号引用的 Prompt([1]..[n] 与 citations 顺序一一对应)。 */
    String buildPrompt(String query, List<SearchHit> hits) {
        StringBuilder sb = new StringBuilder(SYSTEM_PROMPT).append("\n【文档片段】\n");
        for (int i = 0; i < hits.size(); i++) {
            SearchHit h = hits.get(i);
            sb.append('[').append(i + 1).append("] 来源:《").append(h.docName()).append('》');
            if (h.page() != null) {
                sb.append(" 第 ").append(h.page()).append(" 页");
            }
            if (!h.sectionPath().isBlank()) {
                sb.append(" 章节:").append(h.sectionPath());
            }
            sb.append('\n').append(h.text()).append("\n\n");
        }
        sb.append("用户问题:").append(query);
        return sb.toString();
    }

    private String textOf(ChatResponse resp) {
        if (resp == null || resp.getResult() == null || resp.getResult().getOutput() == null) {
            return null;
        }
        return resp.getResult().getOutput().getText();
    }
}
