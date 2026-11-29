package com.enterprise.rag.parse.impl;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import com.enterprise.rag.parse.DocumentParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.ParsedDocument;
import com.enterprise.rag.parse.clean.TextCleaner;

/**
 * Office 解析器(POI):docx(标题样式/段落/表格,保序)、xlsx(工作表→表格块)、pptx(幻灯片→段落,页码=幻灯片号)。
 */
@Component
public class OfficeParser implements DocumentParser {

    private static final DataFormatter FORMATTER = new DataFormatter();

    static {
        // 放宽 zip 膨胀率阈值:docx 内嵌字体(odttf)压缩比极高(实测 0.0099),
        // POI 默认 0.01 会误判为 zip 炸弹拒绝正常文档;0.001 仍能拦截真正的炸弹
        org.apache.poi.openxml4j.util.ZipSecureFile.setMinInflateRatio(0.001);
    }

    @Override
    public List<String> supportedExtensions() {
        return List.of("doc", "docx", "xlsx", "pptx");
    }

    @Override
    public ParsedDocument parse(Path file) throws Exception {
        String name = file.getFileName().toString().toLowerCase();
        List<Block> blocks = name.endsWith(".docx") ? parseDocx(file)
                : name.endsWith(".doc") ? parseDocLegacy(file)
                : name.endsWith(".xlsx") ? parseXlsx(file)
                : parsePptx(file);
        return new ParsedDocument(file.getFileName().toString(), file, blocks,
                TextCleaner.hasEncodingIssue(blocks));
    }

    private List<Block> parseDocx(Path file) throws Exception {
        List<Block> blocks = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(java.nio.file.Files.newInputStream(file))) {
            for (IBodyElement el : doc.getBodyElements()) {
                switch (el.getElementType()) {
                    case PARAGRAPH -> {
                        XWPFParagraph p = (XWPFParagraph) el;
                        String text = TextCleaner.normalizeWhitespace(p.getText());
                        if (text.isEmpty()) {
                            continue;
                        }
                        String style = p.getStyleID() == null ? "" : p.getStyleID().toLowerCase();
                        if (style.startsWith("heading")) {
                            int level = style.length() > 7 ? clampLevel(style.charAt(7) - '0') : 1;
                            blocks.add(Block.heading(level, text, null));
                        } else if (p.getNumFmt() != null || text.matches("^\\s*[-*•]\\s+.*")) {
                            blocks.add(Block.listItem(text.replaceFirst("^\\s*[-*•]\\s+", ""), null));
                        } else {
                            blocks.add(Block.paragraph(text, null));
                        }
                    }
                    case TABLE -> {
                        XWPFTable table = (XWPFTable) el;
                        List<List<String>> rows = new ArrayList<>();
                        for (XWPFTableRow row : table.getRows()) {
                            List<String> cells = new ArrayList<>();
                            for (XWPFTableCell cell : row.getTableCells()) {
                                cells.add(TextCleaner.normalizeWhitespace(cell.getText()));
                            }
                            rows.add(cells);
                        }
                        if (!rows.isEmpty()) {
                            blocks.add(Block.table(rows, null));
                        }
                    }
                    default -> { /* 其余元素类型忽略 */ }
                }
            }
        }
        return blocks;
    }

    /**
     * 老版 .doc(HWPF 只读;利用段落样式识别"标题 1~6";表格结构无法可靠还原,会退化为段落)。
     * 建议源文档尽量转存为 .docx 以保留表格。
     */
    private List<Block> parseDocLegacy(Path file) throws Exception {
        List<Block> blocks = new ArrayList<>();
        try (org.apache.poi.hwpf.HWPFDocument doc =
                new org.apache.poi.hwpf.HWPFDocument(java.nio.file.Files.newInputStream(file))) {
            org.apache.poi.hwpf.model.StyleSheet styles = doc.getStyleSheet();
            org.apache.poi.hwpf.usermodel.Range range = doc.getRange();
            for (int i = 0; i < range.numParagraphs(); i++) {
                org.apache.poi.hwpf.usermodel.Paragraph para = range.getParagraph(i);
                String text = TextCleaner.normalizeWhitespace(para.text());
                if (text.isEmpty()) {
                    continue;
                }
                String styleName = styleName(styles, para.getStyleIndex());
                int headingLevel = headingLevel(styleName);
                if (headingLevel > 0) {
                    blocks.add(Block.heading(headingLevel, text, null));
                } else if (com.enterprise.rag.parse.rule.HeadingHeuristics.isHeading(text)) {
                    // 样式缺失时(如模板直接加粗)用编号规则兜底识别
                    blocks.add(Block.heading(1, text, null));
                } else {
                    blocks.add(Block.paragraph(text, null));
                }
            }
        }
        return blocks;
    }

    private String styleName(org.apache.poi.hwpf.model.StyleSheet styles, int styleIndex) {
        if (styles == null || styleIndex < 0 || styleIndex >= styles.numStyles()) {
            return "";
        }
        var desc = styles.getStyleDescription(styleIndex);
        return desc == null ? "" : String.valueOf(desc.getName());
    }

    /** 从 "标题 1" / "Heading 2" 等样式名解析标题层级,非标题样式返回 0。 */
    private int headingLevel(String styleName) {
        if (styleName == null) {
            return 0;
        }
        String lower = styleName.toLowerCase();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(标题|heading)\\s*(\\d)?", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(styleName);
        if (!m.find()) {
            return 0;
        }
        return m.group(2) == null ? 1 : clampLevel(Integer.parseInt(m.group(2)));
    }

    private List<Block> parseXlsx(Path file) throws Exception {
        List<Block> blocks = new ArrayList<>();
        try (XSSFWorkbook wb = new XSSFWorkbook(java.nio.file.Files.newInputStream(file))) {
            for (Sheet sheet : wb) {
                blocks.add(Block.heading(2, "工作表: " + sheet.getSheetName(), null));
                List<List<String>> rows = new ArrayList<>();
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (int c = 0; c < row.getLastCellNum(); c++) {
                        cells.add(TextCleaner.normalizeWhitespace(
                                row.getCell(c) == null ? "" : FORMATTER.formatCellValue(row.getCell(c))));
                    }
                    if (cells.stream().anyMatch(s -> !s.isEmpty())) {
                        rows.add(cells);
                    }
                }
                if (!rows.isEmpty()) {
                    blocks.add(Block.table(rows, null));
                }
            }
        }
        return blocks;
    }

    private List<Block> parsePptx(Path file) throws Exception {
        List<Block> blocks = new ArrayList<>();
        try (XMLSlideShow ppt = new XMLSlideShow(java.nio.file.Files.newInputStream(file))) {
            var slides = ppt.getSlides();
            for (int i = 0; i < slides.size(); i++) {
                int page = i + 1;
                for (XSLFShape shape : slides.get(i).getShapes()) {
                    if (!(shape instanceof XSLFTextShape textShape)) {
                        continue;
                    }
                    String text = TextCleaner.normalizeWhitespace(textShape.getText());
                    if (text.isEmpty()) {
                        continue;
                    }
                    String shapeName = textShape.getShapeName() == null ? "" : textShape.getShapeName().toLowerCase();
                    if (shapeName.contains("title")) {
                        blocks.add(Block.heading(1, text, page));
                    } else {
                        blocks.add(Block.paragraph(text, page));
                    }
                }
            }
        }
        return blocks;
    }

    private int clampLevel(int v) {
        return Math.max(1, Math.min(6, v));
    }
}
