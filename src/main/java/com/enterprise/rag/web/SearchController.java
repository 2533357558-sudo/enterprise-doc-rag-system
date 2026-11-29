package com.enterprise.rag.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;
import com.enterprise.rag.tenant.TenantResolver;

/**
 * 检索 API(M3):统一溯源格式,供 M4 问答链路与 M6 前端复用。
 * GET /api/search?q=关键词&topK=8
 */
@RestController
public class SearchController {

    private final HybridSearchService searchService;

    public SearchController(HybridSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/api/search")
    public List<SearchHit> search(@RequestParam("q") String query,
                                  @RequestParam(value = "topK", defaultValue = "0") int topK,
                                  @RequestParam(value = "mode", defaultValue = "hybrid") String mode,
                                  @RequestHeader(value = TenantResolver.HEADER, required = false) String vid,
                                  @RequestParam(value = TenantResolver.PARAM, required = false) String vidParam) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("查询词不能为空");
        }
        String tenantId = TenantResolver.resolve(vid, vidParam);
        int k = topK > 0 ? topK : 8;
        return switch (mode) {
            case "bm25" -> searchService.searchBm25Only(query, k, tenantId);
            case "vector" -> searchService.searchVectorOnly(query, k, tenantId);
            case "hybrid" -> searchService.search(query, k, tenantId);
            default -> throw new IllegalArgumentException("mode 仅支持 bm25/vector/hybrid");
        };
    }
}
