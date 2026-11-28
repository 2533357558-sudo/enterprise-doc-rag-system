package com.enterprise.rag.ingest;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.enterprise.rag.es.EsChunkRepository;
import com.enterprise.rag.parse.ParserRegistry;

/**
 * 入库 CLI(profile=cli):INGEST_DIR=目录 → 解析/分块/向量化/写 ES,跑完退出。
 * 用法: INGEST_DIR=C:\...\rag-docs mvn spring-boot:run -Dspring-boot.run.profiles=cli
 */
@Component
@Profile("cli")
public class IngestionCliRunner implements ApplicationRunner {

    private final IngestionService ingestionService;
    private final EsChunkRepository repo;
    private final ParserRegistry parserRegistry;
    private final ApplicationContext context;

    @Value("${app.ingest.dir:}")
    private String ingestDir;

    public IngestionCliRunner(IngestionService ingestionService, EsChunkRepository repo,
                              ParserRegistry parserRegistry, ApplicationContext context) {
        this.ingestionService = ingestionService;
        this.repo = repo;
        this.parserRegistry = parserRegistry;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));

        String evalMode = System.getenv().getOrDefault("EVAL_MODE", "");
        if (!evalMode.isBlank()) {
            return; // 评测任务,交给 EvalCliRunner(两个 Runner 执行顺序不定,必须互斥)
        }

        if (ingestDir == null || ingestDir.isBlank()) {
            System.out.println("用法: INGEST_DIR=<文档目录> mvn spring-boot:run -Dspring-boot.run.profiles=cli");
            exit(1);
            return;
        }

        repo.ensureIndices();
        List<Path> files = new ArrayList<>();
        try (var stream = Files.list(Path.of(ingestDir))) {
            stream.filter(Files::isRegularFile).filter(parserRegistry::supports).forEach(files::add);
        }
        System.out.println("待入库文件: " + files.size());
        int ok = 0;
        int unchanged = 0;
        int failed = 0;
        for (Path file : files) {
            try {
                var result = ingestionService.ingest(file);
                if (result.unchanged()) {
                    unchanged++;
                    System.out.printf("  [跳过] %s(内容未变)%n", result.docName());
                } else {
                    ok++;
                    System.out.printf("  [入库] %s → %d 块 v%d%s%n", result.docName(),
                            result.chunkCount(), result.docVersion(),
                            result.encodingIssue() ? " ⚠编码可疑" : "");
                }
            } catch (Exception e) {
                failed++;
                System.out.println("  [失败] " + file.getFileName() + ": " + e.getMessage());
            }
        }
        System.out.printf("完成: 入库 %d,跳过 %d,失败 %d | ES 总块数 %d,文档 %d%n",
                ok, unchanged, failed, repo.countAllChunks(), repo.countAllDocs());
        exit(failed > 0 ? 1 : 0);
    }

    private void exit(int code) {
        System.exit(SpringApplication.exit(context, () -> code));
    }
}
