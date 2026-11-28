package com.enterprise.rag.retrieval;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

import com.enterprise.rag.es.EsChunkRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class HybridSearchServiceTest {

    private RetrievalProperties props;
    private HybridSearchService service;

    private static SearchHit hit(String id) {
        return new SearchHit(id, "text-" + id, "d", "doc", null, "", 1L, 0f);
    }

    @BeforeEach
    void setUp() {
        props = new RetrievalProperties();
        service = new HybridSearchService(mock(EsChunkRepository.class),
                mock(EmbeddingModel.class), props, List.of());
    }

    @Test
    void 双路共识块排名提升() {
        List<SearchHit> bm25 = List.of(hit("A"), hit("B"), hit("C"));
        List<SearchHit> vector = List.of(hit("B"), hit("C"), hit("D"));

        List<SearchHit> fused = service.fuse(bm25, vector, 4);

        // A=1/61≈0.01639 B=1/61+1/62≈0.03252 C=1/62+1/63≈0.03200 D=1/64≈0.01563
        assertThat(fused.stream().map(SearchHit::chunkId).toList())
                .containsExactly("B", "C", "A", "D");
    }

    @Test
    void 权重配置生效_纯向量模式() {
        props.setBm25Weight(0);
        props.setVectorWeight(1);

        List<SearchHit> fused = service.fuse(
                List.of(hit("A"), hit("B")),
                List.of(hit("C"), hit("D")), 4);

        // BM25 权重为 0 → A/B 不参与,只有 C/D
        assertThat(fused.stream().map(SearchHit::chunkId).toList()).containsExactly("C", "D");
    }

    @Test
    void 融合分数为两路贡献之和() {
        // X 在两条路的排名都是第 1 位(rank=60+1),各贡献 1/61
        List<SearchHit> fused = service.fuse(List.of(hit("X")), List.of(hit("X")), 1);
        double expected = 1.0 / 61 + 1.0 / 61;
        assertThat(fused.get(0).score()).isEqualTo((float) expected);
    }
}
