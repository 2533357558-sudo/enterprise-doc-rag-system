package com.enterprise.rag.parse;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.enterprise.rag.parse.impl.OfficeParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.BlockType;
import com.enterprise.rag.parse.model.ParsedDocument;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用 POI 现场生成真实 docx/xlsx 再解析,验证标题样式识别与表格保真。
 */
class OfficeParserTest {

    private final OfficeParser parser = new OfficeParser();

    @TempDir
    Path tmp;

    @Test
    void docx标题段落与表格保序保真() throws Exception {
        Path f = tmp.resolve("制度.docx");
        try (XWPFDocument doc = new XWPFDocument()) {
            var p1 = doc.createParagraph();
            p1.setStyle("Heading1");
            p1.createRun().setText("第三章 考核办法");
            var p2 = doc.createParagraph();
            p2.createRun().setText("考核周期为每季度一次。");
            XWPFTable table = doc.createTable(2, 2);
            table.getRow(0).getCell(0).setText("等级");
            table.getRow(0).getCell(1).setText("标准");
            table.getRow(1).getCell(0).setText("A");
            table.getRow(1).getCell(1).setText("90分以上");
            try (var out = Files.newOutputStream(f)) {
                doc.write(out);
            }
        }

        ParsedDocument doc = parser.parse(f);
        assertThat(doc.blocks()).extracting(Block::type)
                .containsExactly(BlockType.HEADING, BlockType.PARAGRAPH, BlockType.TABLE);

        assertThat(doc.blocks().get(0).text()).isEqualTo("第三章 考核办法");
        assertThat(doc.blocks().get(0).level()).isEqualTo(1);

        Block table = doc.blocks().get(2);
        assertThat(table.tableRows()).hasSize(2);
        assertThat(table.tableRows().get(1)).containsExactly("A", "90分以上");
    }

    @Test
    void xlsx工作表转为表格块() throws Exception {
        Path f = tmp.resolve("台账.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("项目台账");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("项目");
            header.createCell(1).setCellValue("金额");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("项目A");
            r1.createCell(1).setCellValue(1000);
            try (var out = Files.newOutputStream(f)) {
                wb.write(out);
            }
        }

        ParsedDocument doc = parser.parse(f);
        Block sheetHeading = doc.blocks().get(0);
        assertThat(sheetHeading.text()).contains("工作表: 项目台账");

        Block table = doc.blocks().get(1);
        assertThat(table.type()).isEqualTo(BlockType.TABLE);
        assertThat(table.tableRows().get(1)).containsExactly("项目A", "1000");
    }
}
