package com.enterprise.rag.parse.impl;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.enterprise.rag.parse.DocumentParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * Markdown / 纯文本解析器(手写,无第三方依赖)。
 * 支持 ATX 标题、段落、GFM 表格、无序/有序列表、围栏代码块。
 */
@Component
public class MarkdownParser implements DocumentParser {

    private static final Pattern ATX_HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern UL_ITEM = Pattern.compile("^\\s*[-*+]\\s+(.*)$");
    private static final Pattern OL_ITEM = Pattern.compile("^\\s*\\d+[.)]\\s+(.*)$");
    private static final Pattern FENCE = Pattern.compile("^\\s*```.*$");

    @Override
    public List<String> supportedExtensions() {
        return List.of("md", "markdown", "txt");
    }

    @Override
    public ParsedDocument parse(Path file) throws Exception {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        List<Block> blocks = new ArrayList<>();
        List<String> lines = content.lines().toList();

        StringBuilder paragraph = new StringBuilder();
        boolean inFence = false;
        StringBuilder fenceBuf = new StringBuilder();

        List<List<String>> tableBuf = new ArrayList<>();

        for (String rawLine : lines) {
            String line = rawLine.stripTrailing();

            // 围栏代码块
            if (FENCE.matcher(line).matches()) {
                if (inFence) {
                    blocks.add(Block.code(fenceBuf.toString().stripTrailing(), null));
                    fenceBuf.setLength(0);
                    inFence = false;
                } else {
                    flushParagraph(paragraph, blocks);
                    flushTable(tableBuf, blocks);
                    inFence = true;
                }
                continue;
            }
            if (inFence) {
                fenceBuf.append(line).append('\n');
                continue;
            }

            // GFM 表格
            if (line.startsWith("|") && line.endsWith("|")) {
                if (isTableSeparator(line)) {
                    // 分隔行只用于标记表头,本身不入缓冲;表头已在缓冲中,跳过即可
                    continue;
                }
                flushParagraph(paragraph, blocks);
                tableBuf.add(parseTableRow(line));
                continue;
            }
            if (!tableBuf.isEmpty()) {
                flushTable(tableBuf, blocks);
            }

            // 标题
            Matcher h = ATX_HEADING.matcher(line);
            if (h.matches()) {
                flushParagraph(paragraph, blocks);
                blocks.add(Block.heading(h.group(1).length(), h.group(2).trim(), null));
                continue;
            }
            // 列表项
            Matcher ul = UL_ITEM.matcher(line);
            Matcher ol = OL_ITEM.matcher(line);
            if (ul.matches() || ol.matches()) {
                flushParagraph(paragraph, blocks);
                blocks.add(Block.listItem(ul.matches() ? ul.group(1) : ol.group(1), null));
                continue;
            }
            // 空行 → 段落结束
            if (line.isBlank()) {
                flushParagraph(paragraph, blocks);
                continue;
            }
            // 普通文本 → 累积进段落
            if (!paragraph.isEmpty()) {
                paragraph.append(' ');
            }
            paragraph.append(line.trim());
        }
        flushParagraph(paragraph, blocks);
        flushTable(tableBuf, blocks);
        if (inFence && !fenceBuf.isEmpty()) {
            blocks.add(Block.code(fenceBuf.toString().stripTrailing(), null));
        }
        return new ParsedDocument(file.getFileName().toString(), file, blocks, false);
    }

    private boolean isTableSeparator(String line) {
        return line.replace("|", "").strip().matches("^:?-{3,}:?(:?-{3,}:?)*$");
    }

    private List<String> parseTableRow(String line) {
        String inner = line.substring(1, line.length() - 1);
        List<String> cells = new ArrayList<>();
        for (String cell : inner.split("\\|", -1)) {
            cells.add(cell.trim());
        }
        return cells;
    }

    private void flushParagraph(StringBuilder paragraph, List<Block> blocks) {
        if (!paragraph.isEmpty()) {
            blocks.add(Block.paragraph(paragraph.toString().trim(), null));
            paragraph.setLength(0);
        }
    }

    private void flushTable(List<List<String>> tableBuf, List<Block> blocks) {
        if (!tableBuf.isEmpty()) {
            blocks.add(Block.table(new ArrayList<>(tableBuf), null));
            tableBuf.clear();
        }
    }
}
