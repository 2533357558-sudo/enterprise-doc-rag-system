package com.enterprise.rag.ingest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import com.enterprise.rag.chunk.Chunk;
import com.enterprise.rag.chunk.SemanticChunker;
import com.enterprise.rag.es.EsChunkRepository;
import com.enterprise.rag.parse.ParserRegistry;
import com.enterprise.rag.parse.model.ParsedDocument;

/**
 * 入库流水线:解析 → 分块 → 向量化 → 写 ES(含文档版本与增量更新)。
 * 增量策略:文件内容哈希不变则跳过;变化则 docVersion+1、先删旧块再写新块。
 */
@Service
public class IngestionService {

    private static final int EMBED_BATCH = 10;

    private final ParserRegistry parserRegistry;
    private final SemanticChunker chunker;
    private final EmbeddingModel embeddingModel;
    private final EsChunkRepository repo;

    public IngestionService(ParserRegistry parserRegistry, SemanticChunker chunker,
                            EmbeddingModel embeddingModel, EsChunkRepository repo) {
        this.parserRegistry = parserRegistry;
        this.chunker = chunker;
        this.embeddingModel = embeddingModel;
        this.repo = repo;
    }

    public IngestionResult ingest(Path file) throws Exception {
        return ingest(file, null);
    }

    /** 入库(tenantId 非空时按访客隔离:docId 租户化、元数据与块携带 tenantId、删除限定本租户)。 */
    public IngestionResult ingest(Path file, String tenantId) throws Exception {
        String scope = tenantId == null ? "" : tenantId + "|";
        String docId = sha256(scope + file.toAbsolutePath().normalize()).substring(0, 16);
        String contentHash = sha256(Files.readString(file, StandardCharsets.ISO_8859_1));

        Map<String, Object> old = repo.getDocMeta(docId);
        if (old != null && contentHash.equals(old.get("contentHash"))) {
            return IngestionResult.unchanged(docId, file.getFileName().toString());
        }
        long newVersion = old == null ? 1L : ((Number) old.get("docVersion")).longValue() + 1;
        String updatedAt = Instant.now().toString();

        ParsedDocument parsed = parserRegistry.parse(file);
        List<Chunk> chunks = chunker.chunk(parsed, docId, parsed.fileName(),
                file.toString(), newVersion, updatedAt);

        List<float[]> embeddings = embed(chunks);

        repo.deleteChunksByDocId(docId, tenantId);
        repo.indexChunks(chunks, embeddings, tenantId);

        Map<String, Object> meta = new HashMap<>();
        meta.put("docId", docId);
        meta.put("docName", parsed.fileName());
        meta.put("sourcePath", file.toString());
        meta.put("docVersion", newVersion);
        meta.put("updatedAt", updatedAt);
        meta.put("contentHash", contentHash);
        meta.put("chunkCount", chunks.size());
        meta.put("encodingIssue", parsed.encodingIssue());
        if (tenantId != null) {
            meta.put("tenantId", tenantId);
        }
        repo.putDocMeta(docId, meta);

        return new IngestionResult(docId, parsed.fileName(), chunks.size(), newVersion,
                parsed.encodingIssue(), false);
    }

    private List<float[]> embed(List<Chunk> chunks) {
        List<float[]> result = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i += EMBED_BATCH) {
            int end = Math.min(i + EMBED_BATCH, chunks.size());
            List<String> batch = chunks.subList(i, end).stream().map(Chunk::text).toList();
            result.addAll(embeddingModel.embed(batch));
        }
        return result;
    }

    static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 入库结果(unchanged=true 表示内容未变已跳过)。 */
    public record IngestionResult(String docId, String docName, int chunkCount,
                                  long docVersion, boolean encodingIssue, boolean unchanged) {

        public static IngestionResult unchanged(String docId, String docName) {
            return new IngestionResult(docId, docName, 0, 0, false, true);
        }
    }
}
