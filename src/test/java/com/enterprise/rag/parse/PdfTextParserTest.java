package com.enterprise.rag.parse;

import java.nio.file.Path;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.enterprise.rag.parse.impl.PdfTextParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.ParsedDocument;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用 PDFBox 现场生成真实 PDF 再解析,验证按页提取与标题识别。
 * 中文标题规则待真实文档验证阶段补充样例。
 */
class PdfTextParserTest {

    private final PdfTextParser parser = new PdfTextParser();

    @TempDir
    Path tmp;

    @Test
    void 按页提取并识别编号标题() throws Exception {
        Path pdf = tmp.resolve("test.pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("1. Overview");
                cs.newLineAtOffset(0, -20);
                cs.showText("This is the first body line.");
                cs.newLineAtOffset(0, -15);
                cs.showText("It continues on the same page.");
                cs.endText();
            }
            doc.save(pdf.toFile());
        }

        ParsedDocument doc = parser.parse(pdf);

        Block heading = doc.blocks().get(0);
        assertThat(heading.text()).isEqualTo("1. Overview");
        assertThat(heading.page()).isEqualTo(1);

        Block body = doc.blocks().get(1);
        assertThat(body.text()).contains("first body line").contains("same page");
        assertThat(body.page()).isEqualTo(1);
    }

    @Test
    void 剥离跨页页眉页脚且句末标点行不判标题() throws Exception {
        Path pdf = tmp.resolve("footer.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (int i = 1; i <= 4; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 750);
                    cs.showText("Company Manual Header");
                    cs.newLineAtOffset(0, -40);
                    cs.showText("2.1 Section Title");
                    cs.newLineAtOffset(0, -20);
                    cs.showText("1. This is a list item.");
                    cs.newLineAtOffset(0, -300);
                    cs.showText(i + " PageFooterText");
                    cs.endText();
                }
            }
            doc.save(pdf.toFile());
        }

        ParsedDocument doc = parser.parse(pdf);

        // 页眉(跨页相同首行)与页脚(页码模式)全部剥离
        assertThat(doc.blocks()).noneMatch(b -> b.text().contains("Company Manual Header"));
        assertThat(doc.blocks()).noneMatch(b -> b.text().contains("PageFooterText"));
        // 无句末标点的编号行 → 标题;以句号结尾的编号行 → 列表项(非标题)
        assertThat(doc.blocks()).anyMatch(b -> b.text().equals("2.1 Section Title")
                && b.type() == com.enterprise.rag.parse.model.BlockType.HEADING);
        assertThat(doc.blocks()).anyMatch(b -> b.text().equals("1. This is a list item.")
                && b.type() == com.enterprise.rag.parse.model.BlockType.LIST_ITEM);
    }
}
