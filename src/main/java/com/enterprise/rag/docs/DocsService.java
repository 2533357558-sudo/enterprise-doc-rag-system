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

    /** 保存上传文件(文件名消毒防路径穿越),返回落盘路径。 */
    public Path saveUpload(MultipartFile file) throws IOException {
        String original = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
        String name = original.replaceAll("[\\\\/:*?\"<>|]", "_");
        Files.createDirectories(docsDir);
        Path target = docsDir.resolve(name).toAbsolutePath().normalize();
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
}
