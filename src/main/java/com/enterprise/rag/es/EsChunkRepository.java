package com.enterprise.rag.es;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.enterprise.rag.chunk.Chunk;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.mapping.DenseVectorIndexOptionsType;
import co.elastic.clients.elasticsearch._types.mapping.DenseVectorSimilarity;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;

import com.enterprise.rag.retrieval.SearchHit;

/**
 * 块索引与文档元数据索引的读写。
 * 索引设计(M2 定稿):
 * - rag-chunks: 检索主索引(稠密 1024 维 + BM25 全文 + 溯源元数据)
 * - rag-docs:   文档注册表(docVersion/updatedAt/contentHash,支持增量更新不重建)
 */
@Component
public class EsChunkRepository {

    public static final String CHUNKS_INDEX = "rag-chunks";
    public static final String DOCS_INDEX = "rag-docs";
    public static final int EMBEDDING_DIMS = 1024;

    private final ElasticsearchClient client;

    public EsChunkRepository(ElasticsearchClient client) {
        this.client = client;
    }

    /** 幂等创建索引(映射为最终定稿,勿与 Spring AI 默认 1536 维混用)。 */
    public void ensureIndices() throws IOException {
        if (!client.indices().exists(e -> e.index(CHUNKS_INDEX)).value()) {
            client.indices().create(c -> c.index(CHUNKS_INDEX).mappings(m -> m
                    .properties("embedding", p -> p.denseVector(v -> v
                            .dims(EMBEDDING_DIMS)
                            .index(true)
                            .similarity(DenseVectorSimilarity.Cosine)
                            .indexOptions(o -> o.type(DenseVectorIndexOptionsType.Int8Hnsw).m(16).efConstruction(100))))
                    .properties("text", p -> p.text(t -> t.analyzer("smartcn").searchAnalyzer("smartcn")))
                    .properties("docId", p -> p.keyword(k -> k))
                    .properties("docName", p -> p.text(t -> t.fields("keyword", f -> f.keyword(k -> k))))
                    .properties("sourcePath", p -> p.keyword(k -> k))
                    .properties("page", p -> p.integer(i -> i))
                    .properties("sectionPath", p -> p.text(t -> t))
                    .properties("chunkIndex", p -> p.integer(i -> i))
                    .properties("docVersion", p -> p.integer(i -> i))
                    .properties("updatedAt", p -> p.date(d -> d))
                    .properties("tenantId", p -> p.keyword(k -> k))));
        }
        if (!client.indices().exists(e -> e.index(DOCS_INDEX)).value()) {
            client.indices().create(c -> c.index(DOCS_INDEX).mappings(m -> m
                    .properties("docId", p -> p.keyword(k -> k))
                    .properties("docName", p -> p.text(t -> t.fields("keyword", f -> f.keyword(k -> k))))
                    .properties("sourcePath", p -> p.keyword(k -> k))
                    .properties("docVersion", p -> p.integer(i -> i))
                    .properties("updatedAt", p -> p.date(d -> d))
                    .properties("contentHash", p -> p.keyword(k -> k))
                    .properties("chunkCount", p -> p.integer(i -> i))
                    .properties("encodingIssue", p -> p.boolean_(b -> b))
                    .properties("tenantId", p -> p.keyword(k -> k))));
        }
    }

    /** 现有索引补充 tenantId 映射(兼容老索引动态升级)。 */
    public void ensureTenantField() throws IOException {
        for (String index : new String[]{CHUNKS_INDEX, DOCS_INDEX}) {
            if (!client.indices().exists(e -> e.index(index)).value()) {
                continue;
            }
            var mapping = client.indices().getMapping(g -> g.index(index)).result().get(index).mappings();
            if (mapping == null || mapping.properties() == null || !mapping.properties().containsKey("tenantId")) {
                client.indices().putMapping(p -> p.index(index)
                        .properties("tenantId", prop -> prop.keyword(k -> k)));
            }
        }
    }

    /** 批量写入块(embedding 与 chunk 按序一一对应;tenantId 为 null 时代表无租户过滤场景,如本地评测)。 */
    public void indexChunks(List<Chunk> chunks, List<float[]> embeddings, String tenantId) throws IOException {
        BulkRequest.Builder bulk = new BulkRequest.Builder();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            int idx = i;
            bulk.operations(op -> op.index(ix -> ix.index(CHUNKS_INDEX).id(c.id())
                    .document(chunkDoc(c, embeddings.get(idx), tenantId))));
        }
        client.bulk(bulk.refresh(Refresh.True).build());
    }

    private Map<String, Object> chunkDoc(Chunk c, float[] embedding, String tenantId) {
        Map<String, Object> map = new HashMap<>();
        map.put("embedding", embedding);
        map.put("text", c.text());
        map.put("docId", c.docId());
        map.put("docName", c.docName());
        map.put("sourcePath", c.sourcePath());
        if (c.page() != null) {
            map.put("page", c.page());
        }
        map.put("sectionPath", c.sectionPath());
        map.put("chunkIndex", c.chunkIndex());
        map.put("docVersion", c.docVersion());
        map.put("updatedAt", c.updatedAt());
        if (tenantId != null) {
            map.put("tenantId", tenantId);
        }
        return map;
    }

    /** 删除某文档旧版本的全部块(增量更新:先删后写;tenantId 非空时双重限定防越权)。 */
    public long deleteChunksByDocId(String docId, String tenantId) throws IOException {
        var qb = new co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery.Builder()
                .must(m -> m.term(t -> t.field("docId").value(docId)));
        if (tenantId != null) {
            qb.must(m -> m.term(t -> t.field("tenantId").value(tenantId)));
        }
        return client.deleteByQuery(d -> d.index(CHUNKS_INDEX)
                .query(q -> q.bool(qb.build()))
                .refresh(true)).deleted();
    }

    /** 读取文档注册表条目,不存在返回 null。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getDocMeta(String docId) throws IOException {
        GetResponse<Map> resp = client.get(g -> g.index(DOCS_INDEX).id(docId), Map.class);
        return resp.found() ? (Map<String, Object>) resp.source() : null;
    }

    /** 写入/更新文档注册表条目。 */
    public void putDocMeta(String docId, Map<String, Object> meta) throws IOException {
        client.index(i -> i.index(DOCS_INDEX).id(docId).document(meta).refresh(Refresh.True));
    }

    public long countChunks(String docId) throws IOException {
        Query q = Query.of(qb -> qb.term(t -> t.field("docId").value(docId)));
        return client.count(c -> c.index(CHUNKS_INDEX).query(q)).count();
    }

    public long countAllChunks() throws IOException {
        return client.count(c -> c.index(CHUNKS_INDEX)).count();
    }

    public long countAllDocs() throws IOException {
        return client.count(c -> c.index(DOCS_INDEX)).count();
    }

    /** 文档注册表列表(tenantId 非空时仅返回本访客的文档)。 */
    public List<Map<String, Object>> listDocMeta(String tenantId) throws IOException {
        return listDocMeta(tenantId == null ? null : List.of(tenantId));
    }

    /** 文档注册表列表(tenantIds 非空时返回可见范围内所有成员的文档;共享空间用)。 */
    public List<Map<String, Object>> listDocMeta(List<String> tenantIds) throws IOException {
        SearchResponse<Map> resp;
        if (tenantIds == null) {
            resp = client.search(s -> s.index(DOCS_INDEX).size(200), Map.class);
        } else if (tenantIds.isEmpty()) {
            return List.of();
        } else {
            resp = client.search(s -> s.index(DOCS_INDEX).size(200)
                    .query(tenantTerms(tenantIds)), Map.class);
        }
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (Hit<Map> h : resp.hits().hits()) {
            if (h.source() != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> src = (Map<String, Object>) h.source();
                list.add(src);
            }
        }
        return list;
    }

    /** 删除文档注册条目(强制刷新,删除后立即可见于列表,不依赖默认 1 秒近实时刷新)。 */
    public void deleteDocMeta(String docId) throws IOException {
        client.delete(d -> d.index(DOCS_INDEX).id(docId).refresh(Refresh.True));
    }

    /** 列出块(M5 出题采样用;embedding 不返回)。 */
    public List<SearchHit> listChunks(int limit) throws IOException {
        SearchResponse<Map> resp = client.search(s -> s.index(CHUNKS_INDEX)
                .size(limit)
                .source(src -> src.filter(f -> f.excludes("embedding"))), Map.class);
        return toHits(resp);
    }

    /** 按 id 批量取块(质检核对原文用)。 */
    public List<SearchHit> getChunksByIds(List<String> ids) throws IOException {
        List<SearchHit> hits = new ArrayList<>();
        var resp = client.mget(m -> m.index(CHUNKS_INDEX).ids(ids), Map.class);
        for (var item : resp.docs()) {
            if (item.result() != null && item.result().source() != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> src = (Map<String, Object>) item.result().source();
                hits.add(new SearchHit(
                        item.result().id(),
                        str(src, "text"),
                        str(src, "docId"),
                        str(src, "docName"),
                        src.get("page") == null ? null : ((Number) src.get("page")).intValue(),
                        str(src, "sectionPath"),
                        ((Number) src.get("docVersion")).longValue(),
                        0f));
            }
        }
        return hits;
    }

    /** 按文档取块,按 chunkIndex 升序(M5 总结题采样用)。 */
    public List<SearchHit> chunksByDoc(String docId, int limit) throws IOException {
        return chunksByDoc(docId, limit, null);
    }

    /** 按文档取块(tenantIds 非空时限定可见范围,防越权读他人块)。 */
    public List<SearchHit> chunksByDoc(String docId, int limit, List<String> tenantIds) throws IOException {
        if (tenantIds != null && tenantIds.isEmpty()) {
            return List.of();
        }
        var qb = new co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery.Builder()
                .must(m -> m.term(t -> t.field("docId").value(docId)));
        if (tenantIds != null) {
            qb.filter(tenantTerms(tenantIds));
        }
        SearchResponse<Map> resp = client.search(s -> s.index(CHUNKS_INDEX)
                .query(q -> q.bool(qb.build()))
                .size(limit)
                .sort(so -> so.field(f -> f.field("chunkIndex")
                        .order(co.elastic.clients.elasticsearch._types.SortOrder.Asc)))
                .source(src -> src.filter(f -> f.excludes("embedding"))), Map.class);
        return toHits(resp);
    }

    // ===== 检索(M3) =====

    /** BM25 关键词召回(中文经 smartcn 分词;tenantId 非空时限定本访客文档)。 */
    public List<SearchHit> searchBm25(String query, int size, String tenantId) throws IOException {
        return searchBm25(query, size, tenantId == null ? null : List.of(tenantId));
    }

    /** BM25 关键词召回(tenantIds 非空时限定可见范围;空列表表示无可见文档)。 */
    public List<SearchHit> searchBm25(String query, int size, List<String> tenantIds) throws IOException {
        if (tenantIds != null && tenantIds.isEmpty()) {
            return List.of();
        }
        var builder = new co.elastic.clients.elasticsearch.core.SearchRequest.Builder()
                .index(CHUNKS_INDEX)
                .query(q -> q.match(m -> m.field("text").query(query)))
                .size(size)
                .source(src -> src.filter(f -> f.excludes("embedding")));
        if (tenantIds != null) {
            builder.query(q -> q.bool(b -> b
                    .must(m -> m.match(mm -> mm.field("text").query(query)))
                    .filter(tenantTerms(tenantIds))));
        }
        return toHits(client.search(builder.build(), Map.class));
    }

    /** 稠密向量召回(cosine,int8_hnsw 索引;tenantId 非空时把租户过滤放进 knn 内部,避免后过滤丢召回)。 */
    public List<SearchHit> searchKnn(float[] vector, int size, String tenantId) throws IOException {
        return searchKnn(vector, size, tenantId == null ? null : List.of(tenantId));
    }

    /** 稠密向量召回(tenantIds 非空时把可见范围过滤放进 knn 内部;空列表表示无可见文档)。 */
    public List<SearchHit> searchKnn(float[] vector, int size, List<String> tenantIds) throws IOException {
        if (tenantIds != null && tenantIds.isEmpty()) {
            return List.of();
        }
        List<Float> qv = new ArrayList<>(vector.length);
        for (float f : vector) {
            qv.add(f);
        }
        return toHits(client.search(s -> s.index(CHUNKS_INDEX)
                .knn(k -> {
                    var kb = k.field("embedding").queryVector(qv)
                            .k(size).numCandidates(Math.max(100, size * 2));
                    if (tenantIds != null) {
                        kb.filter(List.of(tenantTerms(tenantIds)));
                    }
                    return kb;
                })
                .size(size)
                .source(src -> src.filter(f -> f.excludes("embedding"))), Map.class));
    }

    /** tenantId 多值 terms 过滤(共享空间可见范围)。 */
    private Query tenantTerms(List<String> tenantIds) {
        return Query.of(q -> q.terms(t -> t.field("tenantId")
                .terms(tt -> tt.value(tenantIds.stream()
                        .map(co.elastic.clients.elasticsearch._types.FieldValue::of)
                        .toList()))));
    }

    @SuppressWarnings("unchecked")
    private List<SearchHit> toHits(SearchResponse<Map> resp) {
        List<SearchHit> hits = new ArrayList<>();
        for (Hit<Map> h : resp.hits().hits()) {
            Map<String, Object> src = h.source();
            if (src == null) {
                continue;
            }
            hits.add(new SearchHit(
                    h.id(),
                    str(src, "text"),
                    str(src, "docId"),
                    str(src, "docName"),
                    src.get("page") == null ? null : ((Number) src.get("page")).intValue(),
                    str(src, "sectionPath"),
                    ((Number) src.get("docVersion")).longValue(),
                    h.score() == null ? 0f : h.score().floatValue()));
        }
        return hits;
    }

    private String str(Map<String, Object> src, String key) {
        Object v = src.get(key);
        return v == null ? "" : String.valueOf(v);
    }
}
