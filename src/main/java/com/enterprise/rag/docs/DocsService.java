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
import com.enterprise.rag.tenant.SpaceService;

/**
 * 文档管理服务(M6):上传保存 → 走入库流水线(内容哈希不变自动跳过 = 重复检测);
 * 列表读取 rag-docs 注册表;删除 = 删块 + 删注册条目。
 */
@Service
public class DocsService {

    private final IngestionService ingestionService;
    private final EsChunkRepository repo;
    private final SpaceService spaceService;
    private final Path docsDir;

    public DocsService(IngestionService ingestionService, EsChunkRepository repo,
                       SpaceService spaceService,
                       @Value("${app.docs.dir:./docs-upload}") String docsDir) {
        this.ingestionService = ingestionService;
        this.repo = repo;
        this.spaceService = spaceService;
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
        return repo.listDocMeta(spaceService.scope(tenantId));
    }

    /** 删除:仅限自己上传的文档(共享空间里他人文档不可删,防误删)。 */
    public Map<String, Object> delete(String docId, String tenantId) throws IOException {
        if (tenantId == null) {
            throw new IllegalArgumentException("缺少访客标识");
        }
        Map<String, Object> meta = repo.getDocMeta(docId);
        if (meta == null) {
            throw new IllegalArgumentException("文档不存在");
        }
        Object owner = meta.get("tenantId");
        if (owner == null || !tenantId.equals(String.valueOf(owner))) {
            throw new IllegalArgumentException("只能删除自己上传的文档(他人共享的文档不可删除)");
        }
        long deletedChunks = repo.deleteChunksByDocId(docId, tenantId);
        repo.deleteDocMeta(docId);
        return Map.of("docId", docId, "deletedChunks", deletedChunks);
    }

    /** 原文件在线查看:校验可见范围(自己+共享空间成员)后流式返回(PDF 浏览器内嵌)。 */
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> viewFile(
            String docId, String tenantId) throws IOException {
        return fileResponse(docId, tenantId, true);
    }

    /** 原文件下载:空间内/空间外可见范围内的文档均可下载(attachment,浏览器保存为原文件名)。 */
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> download(
            String docId, String tenantId) throws IOException {
        return fileResponse(docId, tenantId, false);
    }

    private org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> fileResponse(
            String docId, String tenantId, boolean inline) throws IOException {
        if (!canAccess(docId, tenantId)) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        Map<String, Object> meta = repo.getDocMeta(docId);
        Path file = Path.of(String.valueOf(meta.get("sourcePath")));
        if (!Files.isRegularFile(file)) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        String contentType = mediaTypeOf(file.getFileName().toString());
        String filename = String.valueOf(meta.get("docName")).replace("\"", "");
        String disposition = (inline ? "inline" : "attachment") + "; filename=\"" + filename + "\"";
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_TYPE, contentType)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, disposition)
                .body(new org.springframework.core.io.FileSystemResource(file));
    }

    /** 文本阅读模式:块文本列表(可见范围校验同原文件)。 */
    public List<String> viewText(String docId, String tenantId) throws IOException {
        if (!canAccess(docId, tenantId)) {
            throw new IllegalArgumentException("文档不存在或无权访问");
        }
        return repo.chunksByDoc(docId, 500, spaceService.scope(tenantId)).stream()
                .map(h -> h.text())
                .toList();
    }

    /** 文档是否在访客可见范围内(自己 + 共享空间成员)。 */
    private boolean canAccess(String docId, String tenantId) throws IOException {
        if (tenantId == null) {
            return false;
        }
        Map<String, Object> meta = repo.getDocMeta(docId);
        if (meta == null || meta.get("tenantId") == null) {
            return false;
        }
        List<String> scope = spaceService.scope(tenantId);
        return scope != null && scope.contains(String.valueOf(meta.get("tenantId")));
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
