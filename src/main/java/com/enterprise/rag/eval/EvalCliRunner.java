package com.enterprise.rag.eval;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * 评测 CLI(profile=cli,EVAL_MODE=gen|run):
 * gen → 半自动出题,写 candidates 文件供人工筛题;
 * run → 读 testset.json 跑基线,写 results.json + report.md。
 */
@Component
@Profile("cli")
public class EvalCliRunner implements ApplicationRunner {

    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final TestSetGenerator generator;
    private final EvalRunner runner;
    private final ScreeningService screening;
    private final GoldenRemapper remapper;
    private final ReferenceRefiner refiner;
    private final ApplicationContext context;

    @Value("${app.eval.dir:./eval}")
    private String evalDir;

    public EvalCliRunner(TestSetGenerator generator, EvalRunner runner,
                         ScreeningService screening, GoldenRemapper remapper,
                         ReferenceRefiner refiner, ApplicationContext context) {
        this.generator = generator;
        this.runner = runner;
        this.screening = screening;
        this.remapper = remapper;
        this.refiner = refiner;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
        String mode = System.getenv().getOrDefault("EVAL_MODE", "");
        if (mode.isBlank() && System.getenv().containsKey("INGEST_DIR")) {
            return; // 入库任务(INGEST_DIR 已设),交给 IngestionCliRunner
        }
        Path dir = Path.of(evalDir);
        Files.createDirectories(dir);

        switch (mode) {
            case "gen" -> generate(dir);
            case "screen" -> screen(dir);
            case "remap" -> remap(dir);
            case "refine" -> refine(dir);
            case "retrieval" -> runRetrieval(dir);
            case "run" -> runEval(dir);
            default -> {
                System.out.println("用法: EVAL_MODE=gen|screen|run EVAL_DIR=<目录> mvn spring-boot:run -Dspring-boot.run.profiles=cli");
                exit(1);
                return;
            }
        }
        exit(0);
    }

    /** 质检:读最新 candidates 文件 → qwen-max 按两条标准逐题打分 → 写 screened 文件。 */
    private void screen(Path dir) throws Exception {
        var candidatesFile = Files.list(dir)
                .filter(p -> p.getFileName().toString().startsWith("candidates-") && p.toString().endsWith(".json"))
                .sorted().reduce((a, b) -> b).orElse(null);
        if (candidatesFile == null) {
            System.out.println("未找到 candidates-*.json(请先 EVAL_MODE=gen)");
            exit(1);
            return;
        }
        List<EvalQuestion> candidates = MAPPER.readValue(candidatesFile.toFile(),
                MAPPER.getTypeFactory().constructCollectionType(List.class, EvalQuestion.class));
        System.out.println("质检候选: " + candidates.size() + " 题(来源 " + candidatesFile.getFileName() + ")");
        screening.screen(candidates);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path out = dir.resolve("screened-" + stamp + ".json");
        MAPPER.writeValue(out.toFile(), candidates);
        System.out.println("已写入: " + out.toAbsolutePath());
        candidates.stream().filter(q -> !q.drop).collect(java.util.stream.Collectors.groupingBy(q -> q.type))
                .forEach((t, list) -> System.out.println("  保留 " + t + ": " + list.size() + " 题"));
        System.out.println("剔除明细:");
        candidates.stream().filter(q -> q.drop).forEach(q ->
                System.out.println("  [" + q.type + "] " + q.question.substring(0, Math.min(30, q.question.length())) + " → " + q.screenReason));
    }

    private void generate(Path dir) throws Exception {
        // EVAL_GEN_COUNTS="条款数,跨文档数,总结数" 默认 24,18,18(留余量供筛题)
        String[] counts = System.getenv().getOrDefault("EVAL_GEN_COUNTS", "24,18,18").split(",");
        int factual = Integer.parseInt(counts[0].trim());
        int multi = Integer.parseInt(counts[1].trim());
        int summary = Integer.parseInt(counts[2].trim());
        System.out.printf("开始出题: 条款 %d + 跨文档 %d + 总结 %d%n", factual, multi, summary);
        List<EvalQuestion> candidates = generator.generate(factual, multi, summary);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path out = dir.resolve("candidates-" + stamp + ".json");
        MAPPER.writeValue(out.toFile(), candidates);
        long factualCount = candidates.stream().filter(q -> q.type.equals("factual")).count();
        long multiCount = candidates.stream().filter(q -> q.type.equals("multi_doc")).count();
        long summaryCount = candidates.stream().filter(q -> q.type.equals("summary")).count();
        System.out.printf("候选生成完成: 共 %d 题(条款 %d / 跨文档 %d / 总结 %d)%n", candidates.size(), factualCount, multiCount, summaryCount);
        System.out.println("已写入: " + out.toAbsolutePath());
        System.out.println("下一步:人工筛题(删除不合格题或标记 drop:true),按 20/15/15 留 50 题,改名为 testset.json");
    }

    /** 仅检索三路对照(快速调参,参数经命令行覆盖,如 --app.retrieval.vector-weight=1.5)。 */
    private void runRetrieval(Path dir) throws Exception {
        Path testset = dir.resolve("testset.json");
        if (!Files.exists(testset)) {
            System.out.println("未找到 testset.json");
            exit(1);
            return;
        }
        List<EvalQuestion> questions = MAPPER.readValue(testset.toFile(),
                MAPPER.getTypeFactory().constructCollectionType(List.class, EvalQuestion.class));
        var rows = runner.runRetrievalOnly(questions, 5);
        System.out.println(EvalReport.retrievalMarkdown(rows, 5));
    }

    /** 参考答案修订:依据文档原文重写过窄/歧义参考答案,校准正确率指标。 */
    private void refine(Path dir) throws Exception {
        Path testset = dir.resolve("testset.json");
        if (!Files.exists(testset)) {
            System.out.println("未找到 testset.json");
            exit(1);
            return;
        }
        List<EvalQuestion> questions = MAPPER.readValue(testset.toFile(),
                MAPPER.getTypeFactory().constructCollectionType(List.class, EvalQuestion.class));
        refiner.refine(questions);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path out = dir.resolve("testset-refined-" + stamp + ".json");
        MAPPER.writeValue(out.toFile(), questions);
        System.out.println("参考答案修订完成,已写入: " + out.toAbsolutePath());
        System.out.println("人工复核后覆盖为 testset.json 即可重跑基线");
    }

    /** 金块重映射:索引重建后对齐 goldenChunkIds,并标记依据不存在的弱题。 */
    private void remap(Path dir) throws Exception {
        Path testset = dir.resolve("testset.json");
        if (!Files.exists(testset)) {
            System.out.println("未找到 testset.json");
            exit(1);
            return;
        }
        List<EvalQuestion> questions = MAPPER.readValue(testset.toFile(),
                MAPPER.getTypeFactory().constructCollectionType(List.class, EvalQuestion.class));
        remapper.remap(questions);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path out = dir.resolve("testset-remapped-" + stamp + ".json");
        MAPPER.writeValue(out.toFile(), questions);
        long dropped = questions.stream().filter(q -> q.drop).count();
        System.out.println("重映射完成,已写入: " + out.toAbsolutePath() + "(标记弱题 " + dropped + ")");
        questions.stream().filter(q -> q.drop).forEach(q ->
                System.out.println("  ✗ " + q.id + " | " + q.question.substring(0, Math.min(40, q.question.length())) + " → " + q.screenReason));
    }

    private void runEval(Path dir) throws Exception {
        Path testset = dir.resolve("testset.json");
        if (!Files.exists(testset)) {
            System.out.println("未找到 " + testset.toAbsolutePath() + " —— 请先人工筛题");
            exit(1);
            return;
        }
        List<EvalQuestion> questions = MAPPER.readValue(testset.toFile(),
                MAPPER.getTypeFactory().constructCollectionType(List.class, EvalQuestion.class));
        long dropped = questions.stream().filter(q -> q.drop).count();
        System.out.printf("载入测试集: %d 题(剔除 %d)%n", questions.size() - dropped, dropped);

        EvalReport report = runner.run(questions, 5);

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        MAPPER.writeValue(dir.resolve("results-" + stamp + ".json").toFile(), report.rows());
        Files.writeString(dir.resolve("report-" + stamp + ".md"), report.toMarkdown());
        System.out.println(report.toMarkdown());
    }

    private void exit(int code) {
        System.exit(SpringApplication.exit(context, () -> code));
    }
}
