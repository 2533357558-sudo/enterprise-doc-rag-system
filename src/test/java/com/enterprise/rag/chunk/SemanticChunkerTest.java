package com.enterprise.rag.chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.ParsedDocument;

import static org.assertj.core.api.Assertions.assertThat;

class SemanticChunkerTest {

    private final SemanticChunker chunker = new SemanticChunker();

    private static ParsedDocument doc(List<Block> blocks) {
        return new ParsedDocument("test.pdf", java.nio.file.Path.of("test.pdf"), blocks, false);
    }

    @Test
    void 章节路径随标题栈累积与弹栈() {
        ParsedDocument doc = doc(List.of(
                Block.heading(1, "第一章 总则", 1),
                Block.heading(2, "1.1 适用范围", 1),
                Block.paragraph("本章适用于全体员工。", 1),
                Block.heading(1, "第二章 考核", 3),
                Block.paragraph("考核周期为季度。", 3)));

        List<Chunk> chunks = chunker.chunk(doc, "d1", "test.pdf", "/test.pdf", 1, "2026-11-27");

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).sectionPath()).isEqualTo("第一章 总则 > 1.1 适用范围");
        assertThat(chunks.get(0).page()).isEqualTo(1);
        assertThat(chunks.get(1).sectionPath()).isEqualTo("第二章 考核");
        assertThat(chunks.get(1).page()).isEqualTo(3);
        assertThat(chunks).allMatch(c -> c.docId().equals("d1") && c.docName().equals("test.pdf"));
    }

    @Test
    void 块长受上限约束且序号递增() {
        List<Block> blocks = IntStream.range(0, 30)
                .mapToObj(i -> Block.paragraph("第" + i + "段内容。" + "详".repeat(60), 1))
                .collect(Collectors.toList());
        List<Chunk> chunks = chunker.chunk(doc(blocks), "d1", "t", "/t", 1, "2026-11-27");

        assertThat(chunks.size()).isGreaterThan(2);
        assertThat(chunks).allMatch(c -> c.text().length() <= SemanticChunker.MAX_SIZE + 1);
        assertThat(chunks.stream().map(Chunk::chunkIndex).toList())
                .isEqualTo(IntStream.range(0, chunks.size()).boxed().toList());
    }

    @Test
    void 超长段落按句子切分且带重叠() {
        String longPara = "第一句内容。" + "第二句内容。" + "第三句内容。" + "第四句内容。"
                + "第五句内容。" + "第六句内容。" + "第七句内容。" + "第八句内容。";
        String big = longPara.repeat(20); // 约 1280 字符,远超 800 上限
        ParsedDocument doc = doc(List.of(Block.paragraph(big, 2)));

        List<Chunk> chunks = chunker.chunk(doc, "d1", "t", "/t", 1, "2026-11-27");

        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allMatch(c -> c.text().length() <= SemanticChunker.MAX_SIZE);
        // 内容不丢失:拼接后应包含首尾关键句
        String joined = String.join("", chunks.stream().map(Chunk::text).toList());
        assertThat(joined).contains("第一句内容").contains("第八句内容");
        // 重叠:后一块的开头 = 前一块的结尾 OVERLAP 字符
        String prev = chunks.get(0).text();
        String next = chunks.get(1).text();
        assertThat(next).startsWith(prev.substring(prev.length() - SemanticChunker.SENTENCE_OVERLAP));
    }

    @Test
    void 大表格按行拆分且每个子块保留表头() {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("条款", "内容"));
        for (int i = 1; i <= 25; i++) {
            rows.add(List.of(String.valueOf(i), "本制度第" + i + "条规定内容,条款内容较长以模拟真实表格。"));
        }
        ParsedDocument doc = doc(List.of(Block.table(rows, 5)));

        List<Chunk> chunks = chunker.chunk(doc, "d1", "t", "/t", 1, "2026-11-27");

        assertThat(chunks.size()).isGreaterThanOrEqualTo(3); // 25 行 / 10 行每块 = 3 块
        assertThat(chunks).allMatch(c -> c.text().startsWith("表格") && c.text().contains("条款 | 内容"));
        // 表头 + 每块行数上限
        for (Chunk c : chunks) {
            long dataLines = c.text().lines().count() - 1;
            assertThat(dataLines).isLessThanOrEqualTo(SemanticChunker.MAX_TABLE_ROWS);
        }
    }
}
