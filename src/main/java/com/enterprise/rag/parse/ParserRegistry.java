package com.enterprise.rag.parse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * 解析器路由:按扩展名选择解析器。
 * 新增格式 = 新增一个 {@link DocumentParser} bean 即可,无需改本类。
 */
@Component
public class ParserRegistry {

    private final Map<String, DocumentParser> byExtension = new HashMap<>();

    public ParserRegistry(List<DocumentParser> parsers) {
        for (DocumentParser parser : parsers) {
            for (String ext : parser.supportedExtensions()) {
                byExtension.put(ext.toLowerCase(Locale.ROOT), parser);
            }
        }
    }

    public ParsedDocument parse(Path file) throws Exception {
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("不是有效文件: " + file);
        }
        String ext = extensionOf(file);
        DocumentParser parser = byExtension.get(ext);
        if (parser == null) {
            throw new UnsupportedOperationException(
                    "暂不支持的格式: ." + ext + "(文件: " + file.getFileName() + ")。支持: " + byExtension.keySet());
        }
        return parser.parse(file);
    }

    public boolean supports(Path file) {
        return byExtension.containsKey(extensionOf(file));
    }

    private String extensionOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
