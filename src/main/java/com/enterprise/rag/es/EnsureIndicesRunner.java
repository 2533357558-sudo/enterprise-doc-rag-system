package com.enterprise.rag.es;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 常规启动(非 cli)时确保索引存在并校验映射维度,避免运行时才发现索引缺失。
 * ES 未就绪时重试等待(最多 60 秒)——本地冷启动与 Docker 编排窗口期都靠它兜底。
 */
@Component
@Profile("!cli")
public class EnsureIndicesRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EnsureIndicesRunner.class);
    private static final int MAX_RETRIES = 30;
    private static final long RETRY_INTERVAL_MS = 2000;

    private final EsChunkRepository repo;
    private final com.enterprise.rag.tenant.SpaceService spaceService;

    public EnsureIndicesRunner(EsChunkRepository repo, com.enterprise.rag.tenant.SpaceService spaceService) {
        this.repo = repo;
        this.spaceService = spaceService;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                repo.ensureIndices();
                repo.ensureTenantField();
                spaceService.ensureIndex();
                return;
            } catch (Exception e) {
                if (attempt == MAX_RETRIES) {
                    throw new IllegalStateException("ES 连接失败(重试 " + MAX_RETRIES + " 次): " + e.getMessage(), e);
                }
                log.warn("ES 未就绪(第 {} 次),{}ms 后重试: {}", attempt, RETRY_INTERVAL_MS, e.getMessage());
                Thread.sleep(RETRY_INTERVAL_MS);
            }
        }
    }
}
