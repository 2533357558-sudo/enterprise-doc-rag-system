package com.enterprise.rag.parse;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.enterprise.rag.parse.impl.MarkdownParser;
import com.enterprise.rag.parse.impl.OfficeParser;
import com.enterprise.rag.parse.impl.PdfTextParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.BlockType;
import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * 解析巡检 CLI(M1 验证工具):对每个文件打印块统计、前若干块样本、表格样本。
 * 用法: java -cp target/classes;deps ParseInspectCli <file1> [file2 ...]
 */
public final class ParseInspectCli {

    private ParseInspectCli() {
    }

    public static void main(String[] args) throws Exception {
        // 保证中文输出在任意终端编码下不乱码
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));

        ParserRegistry registry = new ParserRegistry(
                List.of(new MarkdownParser(), new PdfTextParser(), new OfficeParser()));

        for (String arg : args) {
            Path file = Path.of(arg);
            ParsedDocument doc = registry.parse(file);
            print(doc);
        }
    }

    private static void print(ParsedDocument doc) {
        Map<BlockType, Long> stats = doc.blocks().stream()
                .collect(Collectors.groupingBy(Block::type, Collectors.counting()));

        System.out.println("========== " + doc.fileName() + " ==========");
        System.out.println("块统计: " + stats + " | 编码可疑: " + doc.encodingIssue());
        System.out.println("--- 前 12 块样本 ---");
        int shown = 0;
        for (Block b : doc.blocks()) {
            if (shown++ >= 12) {
                break;
            }
            String label = switch (b.type()) {
                case HEADING -> "H" + b.level();
                case PARAGRAPH -> "P";
                case TABLE -> "TBL(" + b.tableRows().size() + "行)";
                case LIST_ITEM -> "LI";
                case CODE -> "CODE";
            };
            String text = b.type() == BlockType.TABLE
                    ? String.join(" | ", b.tableRows().isEmpty() ? List.of() : b.tableRows().get(0))
                    : b.text();
            if (text.length() > 80) {
                text = text.substring(0, 80) + "…";
            }
            System.out.printf("  [%s p=%s] %s%n", label, b.page() == null ? "-" : b.page(), text);
        }
        System.out.println();
    }
}
