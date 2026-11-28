package com.enterprise.rag.parse.model;

import java.nio.file.Path;
import java.util.List;

/**
 * 一份文档的解析结果(统一中间格式)。
 * 后续分块、向量化、入库均以此为准,不感知原始格式。
 *
 * @param fileName     原始文件名(含扩展名)
 * @param sourcePath   原始文件路径
 * @param blocks       按原文顺序排列的内容块
 * @param encodingIssue 编码可疑标记(乱码/缺字比例过高时置 true,供入库告警)
 */
public record ParsedDocument(
        String fileName,
        Path sourcePath,
        List<Block> blocks,
        boolean encodingIssue) {
}
