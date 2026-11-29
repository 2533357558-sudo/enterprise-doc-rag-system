package com.enterprise.rag.chat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;
import com.enterprise.rag.tenant.SpaceService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import org.mockito.ArgumentMatchers;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatServiceTest {

    private HybridSearchService retrieval;
    private ChatModel chatModel;
    private SpaceService spaceService;
    private ChatService service;

    @BeforeEach
    void setUp() throws java.io.IOException {
        retrieval = mock(HybridSearchService.class);
        chatModel = mock(ChatModel.class);
        spaceService = mock(SpaceService.class);
        // Mockito 对 List 返回类型默认给空列表而非 null;评测路径(tenantId=null)需显式返回 null 表示不限租户
        when(spaceService.scope(ArgumentMatchers.isNull())).thenReturn(null);
        service = new ChatService(retrieval, chatModel, spaceService);
    }

    private SearchHit hit(String id, String text, Integer page, String section) {
        return new SearchHit(id, text, "d", "测试文档.pdf", page, section, 1L, 0f);
    }

    @Test
    void Prompt包含编号引用与幻觉约束规则() {
        List<SearchHit> hits = List.of(
                hit("c1", "第一条 员工须按时上下班。", 3, "第一章 考勤"),
                hit("c2", "迟到一次扣款50元。", 4, "第一章 考勤 > 处罚"));

        String prompt = service.buildPrompt("迟到怎么处罚?", hits);

        // 引用编号 [1][2] 与来源元数据(文档名/页码/章节)注入
        assertThat(prompt).contains("[1] 来源:《测试文档.pdf》 第 3 页 章节:第一章 考勤");
        assertThat(prompt).contains("[2] 来源:《测试文档.pdf》 第 4 页 章节:第一章 考勤 > 处罚");
        assertThat(prompt).contains("第一条 员工须按时上下班。");
        assertThat(prompt).contains("用户问题:迟到怎么处罚?");
        // 幻觉约束硬规则 + 句子级引用格式
        assertThat(prompt).contains("每个结论单独成句,句尾紧跟引用编号");
        assertThat(prompt).contains("禁止编造引用编号");
        assertThat(prompt).contains("未在文档中找到相关依据");
        assertThat(prompt).contains("不得引入任何外部知识");
    }

    @Test
    void 阻塞式问答返回答案与引用() {
        List<SearchHit> hits = List.of(hit("c1", "内容A", 1, ""));
        when(retrieval.search(eq("问题?"), eq(ChatService.PROMPT_HITS),
                ArgumentMatchers.<List<String>>isNull())).thenReturn(hits);
        when(chatModel.call(anyString())).thenReturn("答案是 [1] 内容A。");

        Answer answer = service.answer("问题?");

        assertThat(answer.content()).contains("[1]");
        assertThat(answer.citations()).isEqualTo(hits);
    }

    @Test
    void 共享空间问答检索范围包含空间成员() throws java.io.IOException {
        List<SearchHit> hits = List.of(hit("c1", "内容A", 1, ""));
        when(spaceService.scope("tenantA")).thenReturn(List.of("tenantA", "tenantB"));
        when(retrieval.search(eq("问题?"), eq(ChatService.PROMPT_HITS), eq(List.of("tenantA", "tenantB"))))
                .thenReturn(hits);
        when(chatModel.call(anyString())).thenReturn("答案是 [1] 内容A。");

        Answer answer = service.answer("问题?", "tenantA");

        assertThat(answer.citations()).isEqualTo(hits);
        verify(retrieval).search("问题?", ChatService.PROMPT_HITS, List.of("tenantA", "tenantB"));
    }

    @Test
    void 检索为空时直接拒答不调用模型() {
        when(retrieval.search(eq("不存在的问题?"), eq(ChatService.PROMPT_HITS),
                ArgumentMatchers.<List<String>>isNull())).thenReturn(List.of());

        Answer answer = service.answer("不存在的问题?");

        assertThat(answer.content()).contains("未在文档中找到相关依据");
        assertThat(answer.citations()).isEmpty();
        // 模型绝不能被调用(空库幻觉根因)
        verify(chatModel, never()).call(anyString());
        verify(chatModel, never()).stream(any(org.springframework.ai.chat.prompt.Prompt.class));
    }
}
