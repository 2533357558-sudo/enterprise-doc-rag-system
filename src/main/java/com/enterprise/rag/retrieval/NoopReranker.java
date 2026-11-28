package com.enterprise.rag.retrieval;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 默认重排实现:关闭时不改变排序。
 */
@Component
@ConditionalOnProperty(prefix = "app.retrieval.rerank", name = "enabled", havingValue = "false", matchIfMissing = true)
public class NoopReranker implements HitReranker {

    @Override
    public List<SearchHit> rerank(String query, List<SearchHit> hits) {
        return hits;
    }
}
