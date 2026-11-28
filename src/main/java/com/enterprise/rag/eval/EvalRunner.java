package com.enterprise.rag.eval;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.enterprise.rag.chat.Answer;
import com.enterprise.rag.chat.ChatService;
import com.enterprise.rag.retrieval.HybridSearchService;
import com.enterprise.rag.retrieval.SearchHit;

/**
 * 评测 runner:每题执行
 * ① 检索侧(bm25/vector/hybrid 三路对照):hit@K、MRR —— 诊断分块与检索策略;
 * ② 答案侧:LLM-judge 正确率与忠实度 —— 最终验收核心指标。
 */
@Service
public class EvalRunner {

    private final HybridSearchService searchService;
    private final ChatService chatService;
    private final JudgeService judgeService;

    public EvalRunner(HybridSearchService searchService, ChatService chatService, JudgeService judgeService) {
        this.searchService = searchService;
        this.chatService = chatService;
        this.judgeService = judgeService;
    }

    public EvalReport run(List<EvalQuestion> questions, int topK) {
        List<EvalReport.Row> rows = new ArrayList<>();
        for (EvalQuestion q : questions) {
            if (q.drop) {
                continue;
            }
            Set<String> golden = new HashSet<>(q.goldenChunkIds);

            List<SearchHit> hybrid = searchService.search(q.question, topK);
            List<SearchHit> bm25 = searchService.searchBm25Only(q.question, topK);
            List<SearchHit> vector = searchService.searchVectorOnly(q.question, topK);

            Answer answer = chatService.answer(q.question);
            JudgeService.Verdict verdict = judgeService.judge(q, answer);

            rows.add(new EvalReport.Row(
                    q.id, q.type, q.question,
                    hitAtK(hybrid, golden, topK), mrr(hybrid, golden),
                    hitAtK(bm25, golden, topK), hitAtK(vector, golden, topK),
                    verdict.correctness(), verdict.faithfulness(), verdict.reason(),
                    answer.content()));
        }
        return new EvalReport(rows, topK);
    }

    /** 仅检索三路对照(快速调参用,不调 LLM)。 */
    public List<EvalReport.Row> runRetrievalOnly(List<EvalQuestion> questions, int topK) {
        List<EvalReport.Row> rows = new ArrayList<>();
        for (EvalQuestion q : questions) {
            if (q.drop) {
                continue;
            }
            Set<String> golden = new HashSet<>(q.goldenChunkIds);
            List<SearchHit> hybrid = searchService.search(q.question, topK);
            List<SearchHit> bm25 = searchService.searchBm25Only(q.question, topK);
            List<SearchHit> vector = searchService.searchVectorOnly(q.question, topK);
            rows.add(new EvalReport.Row(
                    q.id, q.type, q.question,
                    hitAtK(hybrid, golden, topK), mrr(hybrid, golden),
                    hitAtK(bm25, golden, topK), hitAtK(vector, golden, topK),
                    -1, -1, "", ""));
        }
        return rows;
    }

    private boolean hitAtK(List<SearchHit> hits, Set<String> golden, int k) {
        return hits.stream().limit(k).anyMatch(h -> golden.contains(h.chunkId()));
    }

    private double mrr(List<SearchHit> hits, Set<String> golden) {
        for (int i = 0; i < hits.size(); i++) {
            if (golden.contains(hits.get(i).chunkId())) {
                return 1.0 / (i + 1);
            }
        }
        return 0.0;
    }
}
