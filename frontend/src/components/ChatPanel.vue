<template>
  <div class="chat-panel">
    <!-- ===== 消息列表 ===== -->
    <div ref="listRef" class="chat-messages">
      <div v-for="(m, i) in messages" :key="i" class="message" :class="m.role === 'user' ? 'message--user' : 'message--assistant'">
        <!-- AI:头像固定在气泡左侧;用户:头像固定在气泡最右侧 -->
        <div class="message__avatar">{{ m.role === 'assistant' ? 'AI' : '我' }}</div>
        <div class="message__bubble">
          <template v-if="m.role === 'assistant'">
            <!-- [n] 引用编号 → 蓝色可点击内联标签 -->
            <span v-for="(part, pi) in renderParts(m.content)" :key="pi">
              <el-tag
                v-if="part.cite"
                size="small"
                class="cite-tag"
                @click="openCitation(part.num)"
              >{{ part.text }}</el-tag>
              <span v-else>{{ part.text }}</span>
            </span>
            <span v-if="m.streaming" class="chat-cursor">▍</span>
            <!-- 网络异常:错误提示 + 重试按钮 -->
            <div v-if="m.error" class="chat-error">
              <el-alert type="error" :closable="false" show-icon title="回答中断">
                <div class="chat-error__row">
                  <span>{{ m.error }}</span>
                  <el-button size="small" @click="retry(m)">重试</el-button>
                </div>
              </el-alert>
            </div>
          </template>
          <template v-else>{{ m.content }}</template>
        </div>
      </div>
      <!-- 加载状态提示 -->
      <div v-if="loading" class="message message--assistant">
        <div class="message__avatar">AI</div>
        <div class="message__bubble chat-loading">
          <el-icon class="is-loading"><Loading /></el-icon> 正在检索文档并生成回答…
        </div>
      </div>
    </div>

    <!-- ===== 底部输入区 ===== -->
    <div class="chat-input">
      <!-- 输入框上方提示文案 -->
      <div class="chat-input__hint">
        回答基于已入库文档生成,点击回答中的引用编号可查看原文溯源
      </div>
      <div class="chat-input__row">
        <el-input
          v-model="question"
          type="textarea"
          :rows="2"
          resize="none"
          placeholder="输入问题,例如:员工请假需要办理什么手续?"
          @keydown.enter.exact.prevent="send"
        />
        <el-button
          type="primary"
          class="chat-input__send"
          :disabled="loading || !question.trim()"
          @click="send"
        >发送</el-button>
      </div>
    </div>

    <!-- ===== 溯源抽屉:右侧滑出,展示 SearchHit 完整字段(移动端近全屏) ===== -->
    <el-drawer v-model="citeVisible" title="引用溯源" :size="isMobile ? '92%' : '42%'">
      <div v-if="citation" class="citation">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="文档名称">{{ citation.docName }}</el-descriptions-item>
          <el-descriptions-item label="页码">{{ citation.page ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="章节路径">{{ citation.sectionPath || '-' }}</el-descriptions-item>
          <el-descriptions-item label="文档版本">v{{ citation.docVersion }}</el-descriptions-item>
          <el-descriptions-item label="匹配分数">{{ formatScore(citation.score) }}</el-descriptions-item>
        </el-descriptions>
        <h4 class="citation__title">原文片段</h4>
        <div class="citation__text">{{ citation.text }}</div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, nextTick, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import { useIsMobile } from '../composables/useIsMobile'
import { getVisitorId } from '../composables/useVisitorId'

const { isMobile } = useIsMobile()

// ============================================================
// 后端接口对接点(开发环境经 vite 代理 /api → http://localhost:8080):
//   GET  /api/chat/stream?q=xxx   SSE 流式问答(delta/done/error 事件)
//   POST /api/chat               阻塞式问答(备选,未使用)
//   GET  /api/search?q=xxx       检索接口(溯源抽屉的 citation 即其返回的 SearchHit)
// ============================================================

const question = ref('')
const messages = ref([])
const loading = ref(false)
const citeVisible = ref(false)
const citation = ref(null)
const listRef = ref(null)
let eventSource = null

/** 发送:校验非空 → 入列用户消息 → 发起 SSE 流式请求 */
function send() {
  const q = question.value.trim()
  if (!q || loading.value) return
  messages.value.push({ role: 'user', content: q })
  question.value = ''
  ask(q)
}

/** SSE 流式问答:标准 EventSource;手动管理生命周期,不做自动重连(重连会重复提问) */
function ask(q) {
  loading.value = true
  const msg = { role: 'assistant', content: '', streaming: true, citations: [], error: null, question: q }
  messages.value.push(msg)

  // EventSource 无法自定义请求头,访客 ID 走 vid 查询参数
  eventSource = new EventSource('/api/chat/stream?q=' + encodeURIComponent(q) + '&vid=' + encodeURIComponent(getVisitorId()))
  eventSource.addEventListener('delta', (e) => {
    const d = JSON.parse(e.data)
    msg.content += d.content
    scrollBottom()
  })
  eventSource.addEventListener('done', (e) => {
    const d = JSON.parse(e.data)
    msg.content = d.content
    msg.citations = d.citations
    finish(msg)
  })
  eventSource.addEventListener('error', (e) => {
    msg.error = '网络波动或服务异常,可点击重试'
    finish(msg)
  })
  eventSource.onerror = () => {
    msg.error = '连接中断,可点击重试'
    finish(msg)
  }
}

function finish(msg) {
  msg.streaming = false
  loading.value = false
  if (eventSource) { eventSource.close(); eventSource = null }
  scrollBottom()
}

/** 重试:移除该条失败消息,重新发起同题请求 */
function retry(m) {
  const idx = messages.value.indexOf(m)
  if (idx >= 0) messages.value.splice(idx, 1)
  ask(m.question)
}

/** 将 AI 回复中的 [1][2] 引用编号拆分为可点击部件 */
function renderParts(content) {
  const parts = []
  const re = /\[(\d+)\]/g
  let last = 0
  let m
  while ((m = re.exec(content)) !== null) {
    if (m.index > last) parts.push({ text: content.slice(last, m.index), cite: false })
    parts.push({ text: m[0], cite: true, num: parseInt(m[1]) })
    last = m.index + m[0].length
  }
  if (last < content.length) parts.push({ text: content.slice(last), cite: false })
  return parts.length ? parts : [{ text: content, cite: false }]
}

/** 点击引用标签:按编号取最新一条 AI 消息的 citations 打开溯源抽屉 */
function openCitation(num) {
  const last = [...messages.value].reverse().find(m => m.role === 'assistant' && m.citations?.length)
  const cit = last?.citations?.[num - 1]
  if (!cit) { ElMessage.warning('未找到对应引用片段'); return }
  citation.value = cit
  citeVisible.value = true
}

/** RRF 融合分数为小数,展示保留 4 位 */
function formatScore(s) {
  return typeof s === 'number' ? s.toFixed(4) : '-'
}

function scrollBottom() {
  nextTick(() => { if (listRef.value) listRef.value.scrollTop = listRef.value.scrollHeight })
}

onBeforeUnmount(() => { if (eventSource) eventSource.close() })
</script>

<style scoped>
/* ===== 聊天面板骨架 ===== */
.chat-panel { display: flex; flex-direction: column; height: 100%; }
.chat-messages { flex: 1; overflow-y: auto; padding: 20px 24px; }

/* ===== 消息行与头像(36px 圆形,与气泡顶部对齐) ===== */
.message { display: flex; gap: 10px; margin-bottom: 18px; align-items: flex-start; }
.message__avatar {
  width: 36px; height: 36px; border-radius: 50%; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  font-size: 12px; color: #fff; margin-top: 0;
}
.message--assistant .message__avatar { background: #409eff; }
.message--user { flex-direction: row-reverse; }
.message--user .message__avatar { background: #67c23a; }

/* ===== 气泡规则 =====
 * AI:浅灰背景,圆角 12px,左上角近似直角(4px,视觉上对齐头像)
 * 用户:#1677ff 蓝底白字,圆角 12px,右上角近似直角
 * 最大宽度 75%,自动换行 */
.message__bubble {
  max-width: 75%; padding: 10px 14px; line-height: 1.7;
  white-space: pre-wrap; word-break: break-word; font-size: 14px;
}
.message--assistant .message__bubble {
  background: #f4f4f5; color: #303133;
  border-radius: 4px 12px 12px 12px;
}
.message--user .message__bubble {
  background: #1677ff; color: #fff;
  border-radius: 12px 4px 12px 12px;
}

/* ===== 引用标签(蓝色可点击) ===== */
.cite-tag {
  cursor: pointer; margin: 0 2px;
  color: #1677ff; background: #e8f3ff; border-color: #b3d8ff;
}

/* ===== 打字光标与加载态 ===== */
.chat-cursor { animation: blink 1s infinite; color: #409eff; font-weight: bold; }
@keyframes blink { 50% { opacity: 0; } }
.chat-loading { display: flex; align-items: center; gap: 6px; color: #909399; }

/* ===== 错误提示与重试 ===== */
.chat-error { margin-top: 8px; }
.chat-error__row { display: flex; align-items: center; gap: 8px; margin-top: 6px; }

/* ===== 输入区:提示文案 + 多行输入 + 发送按钮 ===== */
.chat-input { padding: 12px 24px 16px; border-top: 1px solid #e4e7ed; background: #fff; }
.chat-input__hint { font-size: 12px; color: #909399; margin-bottom: 8px; }
.chat-input__row { display: flex; gap: 10px; align-items: flex-end; }
.chat-input__row .el-textarea { flex: 1; }
.chat-input__send { height: 40px; }

/* ===== 移动端适配(ios/Android 浏览器) ===== */
@media (max-width: 768px) {
  .chat-messages { padding: 12px 10px; }
  .message { gap: 8px; margin-bottom: 14px; }
  .message__avatar { width: 32px; height: 32px; font-size: 11px; }
  .message__bubble {
    max-width: 84%; padding: 9px 12px; font-size: 14px; line-height: 1.65;
  }
  .chat-input { padding: 10px 10px 12px; }
  .chat-input__hint { font-size: 11px; margin-bottom: 6px; }
  .chat-input__send { height: 44px; min-width: 64px; padding: 0 12px; }
  /* 移动端软键盘弹出时,给消息区留出余量 */
  .chat-panel { height: 100%; }
}

/* ===== 溯源抽屉内容 ===== */
.citation__title { margin: 16px 0 8px; font-size: 14px; }
.citation__text {
  background: #fafafa; border: 1px solid #ebeef5; border-radius: 6px;
  padding: 12px; line-height: 1.8; white-space: pre-wrap;
  max-height: 55vh; overflow-y: auto; font-size: 13px;
}
</style>
