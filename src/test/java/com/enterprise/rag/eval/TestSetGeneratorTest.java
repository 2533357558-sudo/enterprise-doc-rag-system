package com.enterprise.rag.eval;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.enterprise.rag.retrieval.SearchHit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TestSetGeneratorTest {

    private final TestSetGenerator generator =
            new TestSetGenerator(mock(com.enterprise.rag.es.EsChunkRepository.class),
                    mock(org.springframework.ai.chat.model.ChatModel.class));

    private SearchHit hit(String id, String text) {
        return new SearchHit(id, text, "d", "t.pdf", null, "", 1L, 0f);
    }

    @Test
    void 解析模型输出容忍markdown包裹() {
        String raw = "```json\n{\"question\": \"员工请假需要什么手续?\", \"answer\": \"填写请假单并经总经理核准。\"}\n```";
        EvalQuestion q = generator.parse(raw, "factual", List.of(hit("c1", "片段内容")));
        assertThat(q.question).isEqualTo("员工请假需要什么手续?");
        assertThat(q.answer).contains("请假单");
        assertThat(q.goldenChunkIds).containsExactly("c1");
        assertThat(q.type).isEqualTo("factual");
    }

    @Test
    void 问题照抄原文被过滤() {
        String chunkText = "员工必须提前一个月提出书面辞职申请并经总经理审批。";
        EvalQuestion copy = new EvalQuestion("f-1", "factual",
                "员工必须提前一个月提出书面辞职申请并经总经理审批", "答案内容足够长,超过十个字符。",
                List.of("c1"), "t.pdf");
        assertThat(generator.passesFilters(copy, List.of(hit("c1", chunkText)))).isFalse();

        EvalQuestion good = new EvalQuestion("f-2", "factual",
                "员工辞职需要提前多久提出申请?", "至少提前一个月书面申请。",
                List.of("c1"), "t.pdf");
        assertThat(generator.passesFilters(good, List.of(hit("c1", chunkText)))).isTrue();
    }

    @Test
    void 题长与答长过滤() {
        SearchHit h = hit("c1", "原文内容与问题无关的普通段落。");
        assertThat(generator.passesFilters(
                new EvalQuestion("f-1", "factual", "太短", "答案内容足够长,超过十个字符。", List.of("c1"), "t"), List.of(h)))
                .isFalse();
        assertThat(generator.passesFilters(
                new EvalQuestion("f-2", "factual", "这是一个长度正常的题目?", "短", List.of("c1"), "t"), List.of(h)))
                .isFalse();
    }

    @Test
    void 最长公共子串正确() {
        assertThat(generator.longestCommonSubstring("员工请假制度规定", "员工请假须填写申请单"))
                .isEqualTo("员工请假");
        assertThat(generator.longestCommonSubstring("abc", "def")).isEmpty();
    }
}
