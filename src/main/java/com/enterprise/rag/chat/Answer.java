package com.enterprise.rag.chat;

import java.util.List;

import com.enterprise.rag.retrieval.SearchHit;

/**
 * 问答结果:完整答案 + 本次注入 Prompt 的引用片段(编号顺序 = 注入顺序)。
 * citations 复用 M3 的统一溯源格式,M5 评测与 M6 前端直接使用。
 */
public record Answer(String content, List<SearchHit> citations) {
}
