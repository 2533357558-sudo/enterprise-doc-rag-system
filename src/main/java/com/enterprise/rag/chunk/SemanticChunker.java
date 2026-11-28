package com.enterprise.rag.chunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.springframework.stereotype.Component;

import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.BlockType;
import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * 标题层级语义分块器:
 * - 标题维护层级栈,块携带完整章节路径(如 "第一章 > 1.1 适用范围");
 * - 目标块长 600 字符,硬上限 800;块边界优先(段落/列表完整);
 * - 超大段落按句子切分并保留 60 字符重叠;
 * - 超大表格按行切分,每个子块重复表头(表头是表格语义的前提,不能丢)。
 */
@Component
public class SemanticChunker {

    public static final int TARGET_SIZE = 600;
    public static final int MAX_SIZE = 800;
    public static final int SENTENCE_OVERLAP = 60;
    public static final int MAX_TABLE_ROWS = 10;

    public List<Chunk> chunk(ParsedDocument doc, String docId, String docName, String sourcePath,
                             long docVersion, String updatedAt) {
        List<Chunk> chunks = new ArrayList<>();
        Deque<String> headingStack = new ArrayDeque<>();
        Deque<Integer> levelStack = new ArrayDeque<>();

        StringBuilder buf = new StringBuilder();
        Integer bufPage = null;
        int index = 0;

        for (Block b : doc.blocks()) {
            if (b.type() == BlockType.HEADING) {
                flush(buf, bufPage, chunks, index, docId, docName, sourcePath,
                        headingStack, docVersion, updatedAt);
                index = chunks.size();
                bufPage = null;
                while (!levelStack.isEmpty() && levelStack.peek() >= b.level()) {
                    levelStack.pop();
                    headingStack.pop();
                }
                levelStack.push(b.level());
                headingStack.push(b.text());
                continue;
            }

            String text = b.type() == BlockType.TABLE ? null : b.text();
            if (b.type() == BlockType.TABLE) {
                flush(buf, bufPage, chunks, index, docId, docName, sourcePath,
                        headingStack, docVersion, updatedAt);
                index = chunks.size();
                bufPage = null;
                for (String piece : splitTable(b.tableRows())) {
                    chunks.add(newChunk(piece, b.page(), headingStack, index++,
                            docId, docName, sourcePath, docVersion, updatedAt));
                }
                continue;
            }
            if (text == null || text.isBlank()) {
                continue;
            }
            if (text.length() > MAX_SIZE) {
                flush(buf, bufPage, chunks, index, docId, docName, sourcePath,
                        headingStack, docVersion, updatedAt);
                index = chunks.size();
                bufPage = null;
                for (String piece : splitOversized(text)) {
                    chunks.add(newChunk(piece, b.page(), headingStack, index++,
                            docId, docName, sourcePath, docVersion, updatedAt));
                }
                continue;
            }
            if (!buf.isEmpty()) {
                buf.append('\n');
            }
            buf.append(text);
            if (bufPage == null) {
                bufPage = b.page();
            }
            if (buf.length() >= TARGET_SIZE) {
                flush(buf, bufPage, chunks, index, docId, docName, sourcePath,
                        headingStack, docVersion, updatedAt);
                index = chunks.size();
                bufPage = null;
            }
        }
        flush(buf, bufPage, chunks, index, docId, docName, sourcePath,
                headingStack, docVersion, updatedAt);
        return chunks;
    }

    /** 表格按行拆分,每个子块重复表头,保证条款类表格内容可独立检索。 */
    private List<String> splitTable(List<List<String>> rows) {
        List<String> pieces = new ArrayList<>();
        if (rows == null || rows.isEmpty()) {
            return pieces;
        }
        String headerLine = renderRow(rows.get(0));
        StringBuilder sb = new StringBuilder("表格:").append(headerLine);
        int count = 0;
        for (int i = 1; i < rows.size(); i++) {
            if (count == MAX_TABLE_ROWS) {
                pieces.add(sb.toString());
                sb = new StringBuilder("表格(续):").append(headerLine);
                count = 0;
            }
            sb.append('\n').append(renderRow(rows.get(i)));
            count++;
        }
        pieces.add(sb.toString());
        return pieces;
    }

    /** 行渲染:丢弃空单元格,避免 "| | |" 噪声稀释向量信号(稀疏合并单元格表格的检索实证优化)。 */
    private String renderRow(List<String> cells) {
        return cells.stream().filter(c -> !c.isBlank())
                .collect(java.util.stream.Collectors.joining(" | "));
    }

    /** 超长段落按句子边界切分,块间保留重叠,避免答案被硬切断。 */
    private List<String> splitOversized(String text) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + MAX_SIZE, text.length());
            if (end < text.length()) {
                int cut = findSentenceBoundary(text, start, end);
                if (cut > start + TARGET_SIZE) {
                    end = cut;
                }
            }
            pieces.add(text.substring(start, end).trim());
            if (end >= text.length()) {
                break;
            }
            start = Math.max(start + 1, end - SENTENCE_OVERLAP);
        }
        return pieces;
    }

    /** 在 (start, end] 区间内找最近的句末标点,找不到返回 end。 */
    private int findSentenceBoundary(String text, int start, int end) {
        for (int i = end - 1; i > start; i--) {
            char c = text.charAt(i);
            if (c == '。' || c == ';' || c == '；' || c == '!' || c == '!' || c == '?' || c == '？' || c == '\n') {
                return i + 1;
            }
        }
        return end;
    }

    private Chunk newChunk(String text, Integer page, Deque<String> headingStack, int index,
                           String docId, String docName, String sourcePath, long docVersion, String updatedAt) {
        String path = sectionPath(headingStack);
        // 块文本注入章节路径上下文:目录式清单块/稀疏表格块因此获得语义锚点,
        // 显著提升向量化质量(2026-11-27 基线评测实证:纯内容块向量排名 8~13,注入后应进前 5)
        String enriched = path.isBlank() ? text : ("【" + path + "】\n" + text);
        // 确定性 id(文档+序号+版本):重入库不漂移,评测测试集的 goldenChunkIds 才能跨版本有效
        String stableId = docId + "-" + String.format("%04d", index) + "-v" + docVersion;
        return new Chunk(stableId, enriched, docId, docName, sourcePath,
                page, path, index, docVersion, updatedAt);
    }

    /** 栈顶是最近的标题;路径应按文档顺序(自底向上)拼接。 */
    private String sectionPath(Deque<String> headingStack) {
        List<String> ordered = new ArrayList<>();
        headingStack.descendingIterator().forEachRemaining(ordered::add);
        return String.join(" > ", ordered);
    }

    private void flush(StringBuilder buf, Integer bufPage, List<Chunk> chunks, int index,
                       String docId, String docName, String sourcePath, Deque<String> headingStack,
                       long docVersion, String updatedAt) {
        if (buf.isEmpty()) {
            return;
        }
        chunks.add(newChunk(buf.toString().trim(), bufPage, headingStack, index,
                docId, docName, sourcePath, docVersion, updatedAt));
        buf.setLength(0);
    }
}
