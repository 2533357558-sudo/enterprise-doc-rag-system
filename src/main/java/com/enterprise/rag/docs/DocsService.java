package com.enterprise.rag.docs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.enterprise.rag.es.EsChunkRepository;
import com.enterprise.rag.ingest.IngestionService;

/**
 * 文档管理服务(M6):上传保存 → 走入库流水线(内容哈希不变自动跳过 = 重复检测);
 * 列表读取 rag-docs 注册表;删除 = 删块 + 删注册条目。
 */
@Service
public class DocsService {

    private final IngestionService ingestionService;
    private final EsChunkRepository repo;
    private final Path docsDir;

    public DocsService(IngestionService ingestionService, EsChunkRepository repo,
                       @Value("${app.docs.dir:./docs-upload}") String docsDir) {
        this.ingestionService = ingestionService;
        this.repo = repo;
        this.docsDir = Path.of(docsDir);
    }

    /** 保存上传文件(文件名消毒防路径穿越;按租户分目录,支持在线阅读接口),返回落盘路径。 */
    public Path saveUpload(MultipartFile file, String tenantId) throws IOException {
        String original = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
        String name = original.replaceAll("[\\\\/:*?\"<>|]", "_");
        Path base = docsDir.toAbsolutePath().normalize();
        if (tenantId != null) {
            base = base.resolve(tenantId);
        }
        Files.createDirectories(base);
        Path target = base.resolve(name).normalize();
        if (!target.startsWith(docsDir.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("非法文件名");
        }
        file.transferTo(target);
        return target;
    }

    /** 入库(同路径同内容自动跳过,即重复文件检测;按访客隔离)。 */
    public Map<String, Object> ingest(Path file, String tenantId) throws Exception {
        var result = ingestionService.ingest(file, tenantId);
        Map<String, Object> map = new HashMap<>();
        map.put("docName", result.docName());
        map.put("chunkCount", result.chunkCount());
        map.put("docVersion", result.docVersion());
        map.put("unchanged", result.unchanged());
        map.put("encodingIssue", result.encodingIssue());
        return map;
    }

    public List<Map<String, Object>> list(String tenantId) throws IOException {
        return repo.listDocMeta(tenantId);
    }

    public Map<String, Object> delete(String docId, String tenantId) throws IOException {
        long deletedChunks = repo.deleteChunksByDocId(docId, tenantId);
        repo.deleteDocMeta(docId);
        return Map.of("docId", docId, "deletedChunks", deletedChunks);
    }

    /** 原文件在线查看:校验租户归属后流式返回(Content-Disposition inline,PDF 浏览器内嵌)。 */
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> viewFile(
            String docId, String tenantId) throws IOException {
        Map<String, Object> meta = repo.getDocMeta(docId);
        if (meta == null || tenantId == null || !tenantId.equals(meta.get("tenantId"))) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        Path file = Path.of(String.valueOf(meta.get("sourcePath")));
        if (!Files.isRegularFile(file)) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        String contentType = mediaTypeOf(file.getFileName().toString());
        String filename = String.valueOf(meta.get("docName")).replace("\"", "");
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_TYPE, contentType)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                .body(new org.springframework.core.io.FileSystemResource(file));
    }

    /** 文本阅读模式:块文本列表(租户校验同原文件)。 */
    public List<String> viewText(String docId, String tenantId) throws IOException {
        Map<String, Object> meta = repo.getDocMeta(docId);
        if (meta == null || tenantId == null || !tenantId.equals(meta.get("tenantId"))) {
            throw new IllegalArgumentException("文档不存在或无权访问");
        }
        return repo.chunksByDoc(docId, 500).stream()
                .map(h -> h.text())
                .toList();
    }

    private String mediaTypeOf(String name) {
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "md", "txt" -> "text/plain; charset=UTF-8";
            default -> "application/octet-stream";
        };
    }
}
