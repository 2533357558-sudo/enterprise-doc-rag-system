package com.enterprise.rag.parse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.enterprise.rag.parse.impl.MarkdownParser;
import com.enterprise.rag.parse.model.Block;
import com.enterprise.rag.parse.model.BlockType;
import com.enterprise.rag.parse.model.ParsedDocument;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownParserTest {

    private final MarkdownParser parser = new MarkdownParser();

    @TempDir
    Path tmp;

    @Test
    void 解析标题段落表格与列表() throws Exception {
        String md = """
                # 第一章 总则

                这是第一段正文。
                延续同一段落。

                | 条款 | 内容 |
                |------|------|
                | 1.1  | 本制度自发布之日起施行 |

                - 列表项一
                - 列表项二

                ## 1.2 适用范围

                第二段正文。
                """;
        ParsedDocument doc = parse(md);

        assertThat(doc.blocks()).extracting(Block::type).containsExactly(
                BlockType.HEADING, BlockType.PARAGRAPH, BlockType.TABLE,
                BlockType.LIST_ITEM, BlockType.LIST_ITEM, BlockType.HEADING, BlockType.PARAGRAPH);

        Block h1 = doc.blocks().get(0);
        assertThat(h1.level()).isEqualTo(1);
        assertThat(h1.text()).isEqualTo("第一章 总则");

        Block table = doc.blocks().get(2);
        assertThat(table.tableRows()).hasSize(2);
        assertThat(table.tableRows().get(1)).containsExactly("1.1", "本制度自发布之日起施行");

        // 表格单元格里的条款文本完整保留(表格保真验证)
        assertThat(table.tableRows().get(1).get(1)).contains("本制度自发布之日起施行");
    }

    @Test
    void 解析围栏代码块() throws Exception {
        String md = """
                说明如下:

                ```java
                public static void main(String[] a) {
                    System.out.println("hi");
                }
                ```

                结束。
                """;
        ParsedDocument doc = parse(md);
        Block code = doc.blocks().stream()
                .filter(b -> b.type() == BlockType.CODE).findFirst().orElseThrow();
        assertThat(code.text()).contains("public static void main");
        assertThat(doc.blocks().get(doc.blocks().size() - 1).text()).isEqualTo("结束。");
    }

    private ParsedDocument parse(String content) throws Exception {
        Path f = tmp.resolve("sample.md");
        Files.writeString(f, content);
        return parser.parse(f);
    }
}
