package com.enterprise.rag.parse;

import java.nio.file.Path;
import java.util.List;

import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * 文档解析器接口。每种格式一个实现,由 {@link ParserRegistry} 按扩展名路由。
 */
public interface DocumentParser {

    /** 该解析器支持的扩展名(小写、不含点),如 "pdf"、"md"。 */
    List<String> supportedExtensions();

    /** 解析文件为统一中间格式;格式损坏或不支持时抛 RuntimeException 并携带文件名信息。 */
    ParsedDocument parse(Path file) throws Exception;
}
