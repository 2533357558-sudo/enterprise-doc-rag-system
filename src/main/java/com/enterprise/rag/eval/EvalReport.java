package com.enterprise.rag.eval;

import java.util.List;

/**
 * 评测报告:逐题明细 + 聚合指标(检索侧 hit@K/MRR 三路对照;答案侧正确率/忠实度)。
 */
public class EvalReport {

    public record Row(String id, String type, String question,
                      boolean hitHybrid, double mrrHybrid,
                      boolean hitBm25, boolean hitVector,
                      int correctness, int faithfulness, String reason,
                      String answerContent) {
    }

    private final List<Row> rows;
    private final int topK;

    public EvalReport(List<Row> rows, int topK) {
        this.rows = rows;
        this.topK = topK;
    }

    public List<Row> rows() {
        return rows;
    }

    public int topK() {
        return topK;
    }

    public double hitRateHybrid() {
        return ratio(rows.stream().filter(Row::hitHybrid).count());
    }

    public double hitRateBm25() {
        return ratio(rows.stream().filter(Row::hitBm25).count());
    }

    public double hitRateVector() {
        return ratio(rows.stream().filter(Row::hitVector).count());
    }

    public double mrrHybrid() {
        return rows.isEmpty() ? 0 : rows.stream().mapToDouble(Row::mrrHybrid).sum() / rows.size();
    }

    public double correctnessRate() {
        return ratio(rows.stream().filter(r -> r.correctness() == 1).count());
    }

    public double faithfulnessRate() {
        return ratio(rows.stream().filter(r -> r.faithfulness() == 1).count());
    }

    private double ratio(long count) {
        return rows.isEmpty() ? 0 : (double) count / rows.size();
    }

    public String toMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 评测基线报告(topK=").append(topK).append(",题数=").append(rows.size()).append(")\n\n");
        sb.append("## 聚合指标\n\n");
        sb.append("| 指标 | 值 |\n|---|---|\n");
        sb.append(String.format("| 检索 hybrid hit@%d | **%.1f%%** |%n", topK, hitRateHybrid() * 100));
        sb.append(String.format("| 检索 hybrid MRR | %.3f |%n", mrrHybrid()));
        sb.append(String.format("| 检索 BM25 hit@%d(对照) | %.1f%% |%n", topK, hitRateBm25() * 100));
        sb.append(String.format("| 检索 向量 hit@%d(对照) | %.1f%% |%n", topK, hitRateVector() * 100));
        sb.append(String.format("| 答案 正确率(correctness) | **%.1f%%** |%n", correctnessRate() * 100));
        sb.append(String.format("| 答案 忠实度(faithfulness) | **%.1f%%** |%n", faithfulnessRate() * 100));
        sb.append("\n## 逐题明细\n\n");
        sb.append("| 题 | 类型 | 问题 | hybrid命中 | MRR | BM25 | 向量 | 正确 | 忠实 |\n|---|---|---|---|---|---|---|---|---|\n");
        for (Row r : rows) {
            sb.append("| ").append(r.id()).append(" | ").append(r.type()).append(" | ")
                    .append(escape(r.question())).append(" | ")
                    .append(r.hitHybrid() ? "✓" : "✗").append(" | ")
                    .append(String.format("%.2f", r.mrrHybrid())).append(" | ")
                    .append(r.hitBm25() ? "✓" : "✗").append(" | ")
                    .append(r.hitVector() ? "✓" : "✗").append(" | ")
                    .append(r.correctness() == 1 ? "✓" : "✗").append(" | ")
                    .append(r.faithfulness() == 1 ? "✓" : "✗").append(" |\n");
        }
        return sb.toString();
    }

    private String escape(String s) {
        return s.replace("|", "\\|").replace("\n", " ");
    }

    /** 仅检索模式的报告(调参快速对照,无答案/裁判字段)。 */
    public static String retrievalMarkdown(List<Row> rows, int topK) {
        long n = rows.size();
        long hHybrid = rows.stream().filter(Row::hitHybrid).count();
        long hBm25 = rows.stream().filter(Row::hitBm25).count();
        long hVector = rows.stream().filter(Row::hitVector).count();
        double mrr = n == 0 ? 0 : rows.stream().mapToDouble(Row::mrrHybrid).sum() / n;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("hybrid hit@%d = %.1f%% (%d/%d) | MRR = %.3f%n", topK, hHybrid * 100.0 / n, hHybrid, n, mrr));
        sb.append(String.format("BM25   hit@%d = %.1f%% | 向量 hit@%d = %.1f%%%n", topK, hBm25 * 100.0 / n, topK, hVector * 100.0 / n));
        rows.stream().filter(r -> !r.hitHybrid()).forEach(r ->
                sb.append("  ✗ ").append(r.type()).append(" | ").append(r.question()).append('\n'));
        return sb.toString();
    }
}
