package com.enterprise.rag.retrieval;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import com.enterprise.rag.es.EsChunkRepository;

/**
 * 混合检索:BM25(关键词精确匹配,条款查找刚需)+ 稠密向量(语义召回,跨文档综合)双路召回,
 * 应用侧加权 RRF 融合(权重可配置,独立于 ES 版本演进,逻辑透明可单测)。
 */
@Service
public class HybridSearchService {

    private final EsChunkRepository repo;
    private final EmbeddingModel embeddingModel;
    private final RetrievalProperties props;
    private final List<HitReranker> rerankers;

    public HybridSearchService(EsChunkRepository repo, EmbeddingModel embeddingModel,
                               RetrievalProperties props, List<HitReranker> rerankers) {
        this.repo = repo;
        this.embeddingModel = embeddingModel;
        this.props = props;
        this.rerankers = rerankers;
    }

    public List<SearchHit> search(String query) {
        return search(query, props.getTopK());
    }

    /** 单路对照(评测工具用):纯 BM25。 */
    public List<SearchHit> searchBm25Only(String query, int topK) {
        return searchBm25Only(query, topK, (List<String>) null);
    }

    public List<SearchHit> searchBm25Only(String query, int topK, String tenantId) {
        return searchBm25Only(query, topK, tenantId == null ? null : List.of(tenantId));
    }

    /** tenantIds 非空时限定可见范围(共享空间);null 表示不限租户。 */
    public List<SearchHit> searchBm25Only(String query, int topK, List<String> tenantIds) {
        try {
            return repo.searchBm25(query, topK, tenantIds);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("BM25 检索失败(ES 是否在运行?)", e);
        }
    }

    /** 单路对照(评测工具用):纯向量。 */
    public List<SearchHit> searchVectorOnly(String query, int topK) {
        return searchVectorOnly(query, topK, (List<String>) null);
    }

    public List<SearchHit> searchVectorOnly(String query, int topK, String tenantId) {
        return searchVectorOnly(query, topK, tenantId == null ? null : List.of(tenantId));
    }

    /** tenantIds 非空时限定可见范围(共享空间);null 表示不限租户。 */
    public List<SearchHit> searchVectorOnly(String query, int topK, List<String> tenantIds) {
        float[] queryVector = embeddingModel.embed(query);
        try {
            return repo.searchKnn(queryVector, topK, tenantIds);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("向量检索失败(ES 是否在运行?)", e);
        }
    }

    public List<SearchHit> search(String query, int topK) {
        return search(query, topK, (List<String>) null);
    }

    /** tenantId 非空时检索仅限该访客上传的文档(对外 API 强制传,评测路径传 null)。 */
    public List<SearchHit> search(String query, int topK, String tenantId) {
        return search(query, topK, tenantId == null ? null : List.of(tenantId));
    }

    /** tenantIds 非空时检索限定可见范围(共享空间:自己+成员);null 表示不限租户。 */
    public List<SearchHit> search(String query, int topK, List<String> tenantIds) {
        float[] queryVector = embeddingModel.embed(query);

        final List<SearchHit> bm25Hits;
        final List<SearchHit> vectorHits;
        try {
            bm25Hits = repo.searchBm25(query, props.getRankWindow(), tenantIds);
            vectorHits = repo.searchKnn(queryVector, props.getRankWindow(), tenantIds);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("检索引擎调用失败(ES 是否在运行?)", e);
        }

        List<SearchHit> fused = fuse(bm25Hits, vectorHits, topK);
        if (props.getRerank().isEnabled() && !rerankers.isEmpty()) {
            int n = Math.min(props.getRerank().getTopN(), fused.size());
            fused = rerankers.get(0).rerank(query, fused.subList(0, n));
        }
        return fused;
    }

    /**
     * 加权 RRF:score = Σ weight_i / (rankConstant + rank_i)。
     * 两条路命中同一块时分数累加,天然提升共识块排名。
     */
    List<SearchHit> fuse(List<SearchHit> bm25Hits, List<SearchHit> vectorHits, int topK) {
        Map<String, SearchHit> byId = new HashMap<>();
        Map<String, Double> scores = new HashMap<>();

        accumulate(bm25Hits, props.getBm25Weight(), byId, scores);
        accumulate(vectorHits, props.getVectorWeight(), byId, scores);

        return scores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(topK)
                .map(e -> withScore(byId.get(e.getKey()), e.getValue().floatValue()))
                .toList();
    }

    private void accumulate(List<SearchHit> hits, double weight,
                            Map<String, SearchHit> byId, Map<String, Double> scores) {
        if (weight == 0) {
            return; // 权重为 0 = 该路不参与,不产生零分占位项
        }
        for (int i = 0; i < hits.size(); i++) {
            SearchHit hit = hits.get(i);
            byId.putIfAbsent(hit.chunkId(), hit);
            scores.merge(hit.chunkId(),
                    weight / (props.getRankConstant() + i + 1.0), Double::sum);
        }
    }

    private SearchHit withScore(SearchHit hit, float fusedScore) {
        return new SearchHit(hit.chunkId(), hit.text(), hit.docId(), hit.docName(),
                hit.page(), hit.sectionPath(), hit.docVersion(), fusedScore);
    }
}
