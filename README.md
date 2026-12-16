# 企业级文档 RAG 智能问答系统

基于 **Spring Boot 3.5 + Spring AI Alibaba + Elasticsearch + Vue 3** 的企业内部文档智能问答系统:上传文档 → 自动解析入库 → 混合检索 → 流式问答,每个结论带**句子级引用编号**,可一键溯源至原文(文档/页码/章节)。

## 1. 项目解决什么问题

| 痛点 | 解决方案 |
|---|---|
| 企业制度/手册/报告散落各处,员工查找答案成本高 | 统一入库,自然语言提问,秒级定位条款 |
| 大模型答非所问、编造内容 | 严格"只依据文档片段作答 + 句子级引用编号 + 无依据明确拒答"约束,答案忠实度 86% |
| 文档全文外发云端的安全顾虑 | 向量库与文档全部本地(ES),仅检索片段调用云端 LLM |
| "效果不错"无法量化 | 内置评测工具链:50 题测试集,检索 Top5 命中率 98%、MRR 0.826 |

## 2. 主要功能

- **多格式解析**:PDF(文字版)/ Word(.doc/.docx)/ Excel / PPT / Markdown / 纯文本,表格保真、按页提取、页眉页脚剥离、乱码检测
- **语义分块**:标题层级分块,块携带文档名/页码/章节路径/版本号,确定性 ID
- **混合检索**:BM25(smartcn 中文分词)+ 稠密向量(1024 维 int8 量化)双路召回,加权 RRF 融合(权重可配置)
- **流式问答**:SSE 流式输出、句子级引用、引用编号点击溯源抽屉、断连重试
- **文档管理**:拖拽上传(格式白名单+进度条)、内容哈希重复检测、增量更新(变更自动升版本,无需全量重建)、删除即时生效、原文件下载
- **在线阅读**:PDF 浏览器内嵌预览、其他格式文本阅读,与对话分屏并行,实现"边读边问"
- **多租户隔离**:每位访客自动获得独立文档库,上传/检索/阅读/删除全部按访客隔离,互不可见
- **共享空间(空间码)**:分享空间码,对方绑定后文档库合并共享、可互相问答;删除仅限自己上传的文档;解绑即恢复私库(自己上传的文档始终保留;空间码相当于钥匙,请勿公开)
- **防刷限流**:三层防护(Nginx IP 限流 + 后端访客分钟/日配额 + 答案长度上限),防脚本批量消耗 Token
- **三端自适应**:桌面/平板/手机浏览器自适应布局(768px 断点,移动端文档库抽屉化、阅读器全屏)
- **量化评测**:半自动出题 → 双标准质检 → 三路检索指标 + LLM-judge 打分(裁判经人工抽检校准)
- **容器化部署**:后端/前端双镜像 + docker-compose 一键启动,ES 数据卷持久化

## 3. 安装方法

### 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 21 |
| Maven | 3.9+ |
| Elasticsearch | 8.18.x(本机 zip 或 Docker) |
| Node.js | 20+ |
| 阿里云百炼 API Key | 免费额度即可 |

### Docker Compose 一键启动

```bash
git clone https://github.com/2533357558-sudo/enterprise-doc-rag-system.git
cd enterprise-doc-rag-system
export DASHSCOPE_API_KEY="sk-xxx" # 替换为自己的 Key，勿提交

docker compose up -d --build
```

Compose 会构建自带 `analysis-smartcn` 中文分词插件的 Elasticsearch 8.18.1 镜像。启动后打开 http://localhost，后端健康检查为 http://localhost:8080/api/health。

### 本机开发

按上面的方法克隆仓库。然后在两个终端分别启动 Elasticsearch 和后端，再启动前端：

```bash
# 1. 启动 Elasticsearch(单节点,smartcn 中文分词插件)
# 本机:下载 ES 8.18 zip,解压后安装插件并启动
bin/elasticsearch-plugin install analysis-smartcn
bin/elasticsearch

# 2. 配置并启动后端(Key 经环境变量注入,勿写入配置文件)
export DASHSCOPE_API_KEY="sk-xxx"
mvn spring-boot:run

# 3. 启动前端
cd frontend
npm install
npm run dev        # 打开 http://localhost:5173
```

## 4. 使用方法

### Web 界面

1. 左侧拖拽上传文档(pdf/doc/docx/xlsx/pptx/md/txt,≤50MB),等待入库完成提示
2. 右侧输入自然语言问题,流式查看回答
3. 点击回答中的 `[1][2]` 引用编号,右侧滑出溯源抽屉(文档名/页码/章节路径/原文片段)
4. 文档列表点「阅读」与对话分屏,边读文档边提问(PDF 内嵌预览,其他格式文本模式);点「下载」保存原文件(自己上传的与空间内共享的均可下载)
5. 文档库底部「空间码」:复制你的空间码发给他人,对方「绑定空间」后文档库合并共享、可互相问答(他人文档带「共享」标签,删除仅限自己上传的);点「解绑」恢复自己的文档库;两台设备若曾是同一身份,先在一台点「重置本机身份」再绑定,即成为互相独立的两个成员(互删被拦截)
6. 重复上传同一文件自动提示跳过;上传修改后的同名文件自动升版本;「使用说明」按钮可随时查看指引

### REST API

所有文档与问答接口均按访客隔离,需携带访客标识:请求头 `X-Visitor-Id: <8~64位字母数字>`(SSE/iframe 等无法带头的场景改用查询参数 `vid`)。

```
GET  /api/chat/stream?q=...&vid=...  SSE 流式问答(delta/done/error 事件)
POST /api/chat {"q":"..."}          阻塞式问答
GET  /api/search?q=...&mode=...     检索(bm25/vector/hybrid)
GET  /api/docs                      文档列表
POST /api/docs/upload               上传并入库
DELETE /api/docs/{docId}            删除文档
GET  /api/docs/{docId}/file         原文件在线查看(PDF 浏览器内嵌)
GET  /api/docs/{docId}/text         解析块文本(其他格式文本阅读模式)
GET  /api/docs/{docId}/download     原文件下载(自己与空间内共享文档均可)
GET  /api/health                    健康检查
POST /api/space/join {"code":"..."} 绑定空间码(文档库合并共享)
POST /api/space/leave               解绑,恢复自己的文档库
GET  /api/space/info                我的空间码 / 加入状态 / 空间人数
```

### 评测工具链(命令行)

```bash
EVAL_MODE=gen       mvn spring-boot:run -Dspring-boot.run.profiles=cli  # 出题
EVAL_MODE=screen    mvn spring-boot:run -Dspring-boot.run.profiles=cli  # 质检
EVAL_MODE=retrieval mvn spring-boot:run -Dspring-boot.run.profiles=cli  # 检索调参
EVAL_MODE=run       mvn spring-boot:run -Dspring-boot.run.profiles=cli  # 基线评测
```

## 5. 使用输出示例

提问"文档中对XX事项是如何规定的?"(示例,实际以你入库的文档为准):

```
回答:
根据文档规定,XX事项须先提交申请并附相关材料,经部门负责人审批后方可执行[1]。
审批周期为三个工作日,逾期未反馈视为同意[2]。

点击 [1] → 溯源抽屉:
  文档名称: 内部管理制度.pdf
  页码: 第 12 页
  章节路径: 第五章 审批管理 > 5.2 审批流程
  匹配分数: 0.0328
  原文片段: "……提交申请并附相关材料,经部门负责人审批……"
```

若问题在文档中无依据,系统明确回答"**未在文档中找到相关依据**",不猜测、不拼凑。

## 技术栈

Spring Boot 3.5.10 · Spring AI Alibaba 1.1.2.2 · Elasticsearch 8.18 · Vue 3 · Element Plus · 通义千问 qwen-plus · 26 个单元测试

## 许可证

[MIT](LICENSE)
