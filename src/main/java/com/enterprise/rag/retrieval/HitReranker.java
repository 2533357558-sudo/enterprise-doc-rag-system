package com.enterprise.rag.retrieval;

import java.util.List;

/**
 * 重排接缝:开关由 app.retrieval.rerank.enabled 控制。
 * 默认 Noop 实现;M7 评测后若开启,用 DashScope 原生 rerank API 接入
 * (SAA extensions 的 rerank 组件版本线不完整,不依赖)。
 */
public interface HitReranker {

    List<SearchHit> rerank(String query, List<SearchHit> hits);
}
