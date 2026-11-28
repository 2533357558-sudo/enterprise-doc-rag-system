package com.enterprise.rag.parse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.enterprise.rag.parse.impl.MarkdownParser;
import com.enterprise.rag.parse.impl.OfficeParser;
import com.enterprise.rag.parse.impl.PdfTextParser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParserRegistryTest {

    private final ParserRegistry registry = new ParserRegistry(
            List.of(new MarkdownParser(), new PdfTextParser(), new OfficeParser()));

    @TempDir
    Path tmp;

    @Test
    void 按扩展名路由() throws Exception {
        Path md = tmp.resolve("a.md");
        Files.writeString(md, "# 标题\n\n正文。");
        assertThat(registry.supports(md)).isTrue();
        assertThat(registry.parse(md).blocks()).hasSize(2);
    }

    @Test
    void 不支持格式给出清晰报错() throws Exception {
        Path doc = tmp.resolve("notes.html");
        Files.writeString(doc, "<p>legacy content</p>");
        assertThat(registry.supports(doc)).isFalse();
        assertThatThrownBy(() -> registry.parse(doc))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("html")
                .hasMessageContaining("支持");
    }
}
