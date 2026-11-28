package com.enterprise.rag.eval;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

import com.enterprise.rag.chat.Answer;
import com.enterprise.rag.retrieval.SearchHit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JudgeServiceTest {

    private final JudgeService judge = new JudgeService(mock(ChatModel.class));

    @Test
    void 裁判Prompt包含二元标准与三个输入() {
        EvalQuestion q = new EvalQuestion("f-1", "factual", "员工辞职提前多久?",
                "至少一个月书面申请。", List.of("c1"), "t.pdf");
        Answer answer = new Answer("答案是至少一个月。", List.of(
                new SearchHit("c1", "员工必须提前一个月提出书面辞职申请。", "d", "t.pdf", 2, "第一章", 1L, 0f)));

        String prompt = judge.buildJudgePrompt(q, answer);

        assertThat(prompt).contains("【问题】").contains("员工辞职提前多久?");
        assertThat(prompt).contains("【参考答案】").contains("至少一个月书面申请");
        assertThat(prompt).contains("【模型答案】").contains("答案是至少一个月");
        assertThat(prompt).contains("【文档片段】").contains("员工必须提前一个月提出书面辞职申请");
        assertThat(prompt).contains("correctness");
        assertThat(prompt).contains("faithfulness");
        assertThat(prompt).contains("没有编造或片段外内容");
        assertThat(prompt).contains("输出严格 JSON");
    }
}
