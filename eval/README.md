# 评测工具链说明

本目录承载评测数据文件(测试集/评测报告),由 `src/main/java/com/enterprise/rag/eval/` 下的评测工具链读写:

| 工具 | CLI 模式 | 说明 |
|---|---|---|
| 出题 | `EVAL_MODE=gen` | 从 ES 块采样,LLM 生成候选题目 |
| 质检 | `EVAL_MODE=screen` | 按两条标准(答案有原文依据无歧义;剔除零散主观)初筛 |
| 金块重映射 | `EVAL_MODE=remap` | 索引重建后对齐 goldenChunkIds |
| 参考答案修订 | `EVAL_MODE=refine` | 依据文档原文修订过窄/歧义参考答案 |
| 检索调参 | `EVAL_MODE=retrieval` | 三路检索指标快速对照(hit@k/MRR) |
| 基线评测 | `EVAL_MODE=run` | 检索指标 + LLM-judge 正确率/忠实度 |

## 关于测试集

50 题评测集(条款/跨文档/总结 = 20/15/15)基于企业内部样本文档生成,包含业务内容,**未随公开仓库发布**。

量化结果(评测配置:50 题、hybrid topK=5、裁判 qwen-max 经人工抽检校准):

- 检索 Top5 命中率 **98.0%**,MRR **0.826**
- 答案忠实度 **86.0%**,正确率 **68.0%**(参考答案修订后标定)

如需复现评测:准备文档 → `EVAL_MODE=gen` 出题 → `screen` 质检 → 人工筛题 → `run` 跑基线。
