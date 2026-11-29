package com.enterprise.rag.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;
import com.enterprise.rag.tenant.SpaceService;
import com.enterprise.rag.tenant.TenantResolver;

/**
 * 检索 API(M3):统一溯源格式,供 M4 问答链路与 M6 前端复用。
 * GET /api/search?q=关键词&topK=8
 */
@RestController
public class SearchController {

    private final HybridSearchService searchService;
    private final SpaceService spaceService;

    public SearchController(HybridSearchService searchService, SpaceService spaceService) {
        this.searchService = searchService;
        this.spaceService = spaceService;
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
        List<String> scope = scopeOf(tenantId);
        int k = topK > 0 ? topK : 8;
        return switch (mode) {
            case "bm25" -> searchService.searchBm25Only(query, k, scope);
            case "vector" -> searchService.searchVectorOnly(query, k, scope);
            case "hybrid" -> searchService.search(query, k, scope);
            default -> throw new IllegalArgumentException("mode 仅支持 bm25/vector/hybrid");
        };
    }

    private List<String> scopeOf(String tenantId) {
        try {
            return spaceService.scope(tenantId);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("共享空间信息读取失败(ES 是否在运行?)", e);
        }
    }
}
