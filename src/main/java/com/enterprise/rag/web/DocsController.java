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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.enterprise.rag.docs.DocsService;
import com.enterprise.rag.parse.ParserRegistry;
import com.enterprise.rag.tenant.TenantResolver;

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
    public List<Map<String, Object>> list(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) throws Exception {
        return docsService.list(TenantResolver.resolve(vid, vidParam));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @RequestParam("file") MultipartFile file) throws Exception {
        String tenantId = TenantResolver.resolve(vid, vidParam);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件为空");
        }
        // 格式白名单校验(与解析器支持范围一致)
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        Path probe = Path.of(name);
        if (!parserRegistry.supports(probe)) {
            throw new IllegalArgumentException("不支持的文件格式: " + name + "(支持: pdf/doc/docx/xlsx/pptx/md/txt)");
        }
        Path saved = docsService.saveUpload(file, tenantId);
        return docsService.ingest(saved, tenantId);
    }

    /** 在线查看原文件(PDF 浏览器内嵌预览;iframe 无法自定义头,支持 vid 查询参数)。 */
    @GetMapping("/{docId}/file")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> viewFile(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @PathVariable String docId) throws Exception {
        return docsService.viewFile(docId, TenantResolver.resolve(vid, vidParam));
    }

    /** 下载原文件(空间内/空间外可见范围内的文档均可下载;vid 查询参数供浏览器直接打开)。 */
    @GetMapping("/{docId}/download")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> download(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @PathVariable String docId) throws Exception {
        return docsService.download(docId, TenantResolver.resolve(vid, vidParam));
    }

    /** 文本阅读模式:返回该文档已解析的全部块文本(Word/Excel 等无法浏览器内嵌渲染的格式)。 */
    @GetMapping("/{docId}/text")
    public java.util.List<String> viewText(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @PathVariable String docId) throws Exception {
        return docsService.viewText(docId, TenantResolver.resolve(vid, vidParam));
    }

    @DeleteMapping("/{docId}")
    public Map<String, Object> delete(
            @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
            @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam,
            @PathVariable String docId) throws Exception {
        return docsService.delete(docId, TenantResolver.resolve(vid, vidParam));
    }
}
