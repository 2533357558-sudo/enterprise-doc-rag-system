package com.enterprise.rag.retrieval;

/**
 * 检索结果的统一溯源格式(M3 定稿,贯通 M4 Prompt 注入与 M6 前端展示)。
 * 字段约定:前端高亮定位用 docName+page+sectionPath+text;引用编号由 M4 按 hit 顺序生成。
 */
public record SearchHit(
        String chunkId,
        String text,
        String docId,
        String docName,
        Integer page,
        String sectionPath,
        long docVersion,
        float score) {
}
