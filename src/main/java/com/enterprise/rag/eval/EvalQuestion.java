package com.enterprise.rag.eval;

import java.util.List;

/**
 * 测试集题目(M5 定稿格式,JSON 序列化)。
 * type: factual=条款/事实查找 | multi_doc=跨文档综合 | summary=长文档总结
 * goldenChunkIds:答案原文所在的块(检索指标打分的金标准)
 * drop:人工筛题时置 true 剔除
 */
public class EvalQuestion {
    public String id;
    public String type;
    public String question;
    public String answer;
    public List<String> goldenChunkIds;
    public String docNames;
    public boolean drop;
    /** 质检理由(LLM 初筛时填写,供人工复核) */
    public String screenReason;

    public EvalQuestion() {
    }

    public EvalQuestion(String id, String type, String question, String answer,
                        List<String> goldenChunkIds, String docNames) {
        this.id = id;
        this.type = type;
        this.question = question;
        this.answer = answer;
        this.goldenChunkIds = goldenChunkIds;
        this.docNames = docNames;
    }
}
