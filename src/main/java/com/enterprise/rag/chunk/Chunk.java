package com.enterprise.rag.chunk;

/**
 * 入库前的最小检索单元。
 * 元数据是溯源的核心依赖:M2 要求携带文档名/页码/章节路径/文档版本/更新时间。
 *
 * @param sectionPath 章节层级路径,如 "第一章 总则 > 1.1 适用范围"
 * @param page        起始页码(1 起;无页码信息为 null)
 * @param docVersion  文档版本号,增量更新时 +1
 */
public record Chunk(
        String id,
        String text,
        String docId,
        String docName,
        String sourcePath,
        Integer page,
        String sectionPath,
        int chunkIndex,
        long docVersion,
        String updatedAt) {
}
