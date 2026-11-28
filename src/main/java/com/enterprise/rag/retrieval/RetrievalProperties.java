package com.enterprise.rag.retrieval;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 检索配置(全部可调,供 M7 评测调优逐项扫参):
 * - RRF 加权融合:bm25Weight / vectorWeight 独立可调,适配不同问答场景;
 * - rankConstant / rankWindow:RRF 常数与两路召回窗口;
 * - topK:最终返回条数;
 * - rerank:开关 + 送入重排的候选数。
 */
@ConfigurationProperties(prefix = "app.retrieval")
public class RetrievalProperties {

    private double bm25Weight = 1.0;
    private double vectorWeight = 1.0;
    private int rankConstant = 60;
    private int rankWindow = 50;
    private int topK = 8;
    private Rerank rerank = new Rerank();

    public static class Rerank {
        private boolean enabled = false;
        private int topN = 8;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getTopN() {
            return topN;
        }

        public void setTopN(int topN) {
            this.topN = topN;
        }
    }

    public double getBm25Weight() {
        return bm25Weight;
    }

    public void setBm25Weight(double bm25Weight) {
        this.bm25Weight = bm25Weight;
    }

    public double getVectorWeight() {
        return vectorWeight;
    }

    public void setVectorWeight(double vectorWeight) {
        this.vectorWeight = vectorWeight;
    }

    public int getRankConstant() {
        return rankConstant;
    }

    public void setRankConstant(int rankConstant) {
        this.rankConstant = rankConstant;
    }

    public int getRankWindow() {
        return rankWindow;
    }

    public void setRankWindow(int rankWindow) {
        this.rankWindow = rankWindow;
    }

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public Rerank getRerank() {
        return rerank;
    }

    public void setRerank(Rerank rerank) {
        this.rerank = rerank;
    }
}
