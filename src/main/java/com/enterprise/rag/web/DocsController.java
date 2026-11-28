package com.enterprise.rag.web;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.enterprise.rag.docs.DocsService;
import com.enterprise.rag.parse.ParserRegistry;

/**
 * 文档管理 API(M6):
 * - GET  /api/docs            文档列表(名称/版本/更新时间/块数/编码标记)
 * - POST /api/docs/upload     上传(格式白名单 + 内容哈希重复检测)→ 自动入库
 * - DELETE /api/docs/{docId}  删除(块 + 注册条目)
 */
@RestController
@RequestMapping("/api/docs")
public class DocsController {

    private final DocsService docsService;
    private final ParserRegistry parserRegistry;

    public DocsController(DocsService docsService, ParserRegistry parserRegistry) {
        this.docsService = docsService;
        this.parserRegistry = parserRegistry;
    }

    @GetMapping
    public List<Map<String, Object>> list() throws Exception {
        return docsService.list();
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件为空");
        }
        // 格式白名单校验(与解析器支持范围一致)
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        Path probe = Path.of(name);
        if (!parserRegistry.supports(probe)) {
            throw new IllegalArgumentException("不支持的文件格式: " + name + "(支持: pdf/doc/docx/xlsx/pptx/md/txt)");
        }
        Path saved = docsService.saveUpload(file);
        return docsService.ingest(saved);
    }

    @DeleteMapping("/{docId}")
    public Map<String, Object> delete(@PathVariable String docId) throws Exception {
        return docsService.delete(docId);
    }
}
