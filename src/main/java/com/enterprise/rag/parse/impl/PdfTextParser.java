package com.enterprise.rag.parse.impl;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import com.enterprise.rag.parse.DocumentParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.ParsedDocument;
import com.enterprise.rag.parse.clean.TextCleaner;
import com.enterprise.rag.parse.rule.HeadingHeuristics;

/**
 * 文字版 PDF 解析器(PDFBox,按页提取,页码用于溯源)。
 * 真实文档验证(2026-11-27)后调优的规则:
 * 1. 标题识别:见 {@link HeadingHeuristics};
 * 2. 编号列表项("1. "、"一、")独立成块,不再与上文合并成一段;
 * 3. 页眉页脚:跨页高频出现的首行/末行 + 页码模式("N"、"N 短文本")统一剥离。
 */
@Component
public class PdfTextParser implements DocumentParser {

    /** 列表项前缀:"1. " "2、" "3) " 或 "一、" */
    private static final Pattern LIST_PREFIX = Pattern.compile("^\\d{1,3}[、.)]\\s+|^[一二三四五六七八九十]{1,3}[、.]\\s+");

    /** 页脚页码模式:"10" 或 "3 每天进步一点点" */
    private static final Pattern PAGE_FOOTER = Pattern.compile("^\\d{1,4}$|^\\d{1,3}\\s+\\S{1,15}$");

    @Override
    public List<String> supportedExtensions() {
        return List.of("pdf");
    }

    @Override
    public ParsedDocument parse(Path file) throws Exception {
        List<List<String>> pageLines = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int pages = doc.getNumberOfPages();
            for (int p = 1; p <= pages; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                List<String> lines = new ArrayList<>();
                for (String raw : stripper.getText(doc).split("\\R")) {
                    String line = TextCleaner.normalizeWhitespace(raw);
                    if (!line.isEmpty()) {
                        lines.add(line);
                    }
                }
                pageLines.add(lines);
            }
        }

        stripRepeatedHeaderFooter(pageLines);

        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < pageLines.size(); i++) {
            blocks.addAll(splitPage(pageLines.get(i), i + 1));
        }
        boolean encodingIssue = TextCleaner.hasEncodingIssue(blocks);
        return new ParsedDocument(file.getFileName().toString(), file, blocks, encodingIssue);
    }

    /** 跨页高频首行/末行 = 页眉/页脚;页码模式行直接剥离。 */
    private void stripRepeatedHeaderFooter(List<List<String>> pageLines) {
        int pages = pageLines.size();
        if (pages < 3) {
            return;
        }
        Map<String, Integer> firstCount = new HashMap<>();
        Map<String, Integer> lastCount = new HashMap<>();
        for (List<String> lines : pageLines) {
            if (!lines.isEmpty()) {
                firstCount.merge(lines.get(0), 1, Integer::sum);
                lastCount.merge(lines.get(lines.size() - 1), 1, Integer::sum);
            }
        }
        int threshold = Math.max(3, pages / 2);
        Set<String> stripHead = new HashSet<>();
        Set<String> stripTail = new HashSet<>();
        firstCount.forEach((k, v) -> { if (v >= threshold) stripHead.add(k); });
        lastCount.forEach((k, v) -> { if (v >= threshold) stripTail.add(k); });

        for (List<String> lines : pageLines) {
            while (!lines.isEmpty() && (stripHead.contains(lines.get(0)) || PAGE_FOOTER.matcher(lines.get(0)).matches())) {
                lines.remove(0);
            }
            while (!lines.isEmpty()
                    && (stripTail.contains(lines.get(lines.size() - 1))
                    || PAGE_FOOTER.matcher(lines.get(lines.size() - 1)).matches())) {
                lines.remove(lines.size() - 1);
            }
        }
    }

    private List<Block> splitPage(List<String> lines, int page) {
        List<Block> blocks = new ArrayList<>();
        StringBuilder paragraph = new StringBuilder();
        for (String line : lines) {
            if (HeadingHeuristics.isHeading(line)) {
                flush(paragraph, blocks, page);
                blocks.add(Block.heading(1, line, page));
            } else if (LIST_PREFIX.matcher(line).find()) {
                flush(paragraph, blocks, page);
                blocks.add(Block.listItem(line, page));
            } else {
                if (!paragraph.isEmpty()) {
                    paragraph.append(' ');
                }
                paragraph.append(line);
            }
        }
        flush(paragraph, blocks, page);
        return blocks;
    }

    private void flush(StringBuilder paragraph, List<Block> blocks, int page) {
        if (!paragraph.isEmpty()) {
            blocks.add(Block.paragraph(paragraph.toString().trim(), page));
            paragraph.setLength(0);
        }
    }
}
