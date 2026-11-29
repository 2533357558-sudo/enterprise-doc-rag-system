<template>
  <el-container class="app">
    <el-header class="app-header" :class="{ 'app-header--mobile': isMobile }">
      <el-button
        v-if="isMobile"
        class="app-header__docs"
        text
        @click="docsVisible = true"
      >
        <el-icon><FolderOpened /></el-icon> 文档库
      </el-button>
      <h2 class="app-title">企业文档智能问答</h2>
      <span v-if="!isMobile" class="app-subtitle">检索增强问答 · 答案溯源</span>
    </el-header>

    <el-container class="app-body">
      <!-- 桌面端:左侧固定侧边栏 -->
      <el-aside v-if="!isMobile" width="280px" class="app-sidebar">
        <DocManager />
      </el-aside>
      <!-- 移动端:文档库收纳进左侧抽屉 -->
      <el-drawer
        v-model="docsVisible"
        direction="ltr"
        size="85%"
        title="文档库"
        class="app-drawer"
      >
        <DocManager />
      </el-drawer>

      <el-main class="app-main">
        <!-- 阅读模式:文档阅读器与对话并行(桌面 45%/55% 分屏;移动端阅读器全屏覆盖) -->
        <div class="main-split" :class="{ 'main-split--reading': readerDoc }">
          <DocReader v-if="readerDoc" :doc="readerDoc" class="main-split__reader" />
          <div class="main-split__chat" :class="{ 'main-split__chat--hidden': readerDoc && isMobile }">
            <ChatPanel />
          </div>
        </div>
      </el-main>
    </el-container>

    <!-- ===== 使用说明弹窗(首次访问自动弹出;文档库内「使用说明」按钮可随时点开) ===== -->
    <el-dialog
      v-model="usageVisible"
      title="使用说明"
      :width="isMobile ? '92%' : '520px'"
      :close-on-click-modal="false"
      align-center
      class="usage-dialog"
    >
      <ol class="usage-steps">
        <li><strong>上传文档</strong>:{{ isMobile ? '点击左上角「文档库」按钮' : '在左侧「文档库」面板' }},拖拽或点击上传 PDF / Word / Excel / PPT / Markdown 等文件</li>
        <li><strong>提出问题</strong>:在输入框输入关于文档内容的问题并发送,答案基于你上传的文档实时生成</li>
        <li><strong>引用溯源</strong>:点击答案中的蓝色编号 [1][2],可查看原文出处(文档名 / 页码 / 章节 / 原文片段)</li>
        <li><strong>空间码</strong>:在「文档库」底部复制你的空间码发给他人,对方绑定后你们的文档库合并共享、可互相提问(删除仅限自己上传的文档);点「解绑」恢复自己的文档库,自己上传的文档始终保留;空间码相当于钥匙,不要公开发布</li>
        <li><strong>诚实作答</strong>:文档中没有依据时,系统会明确告知"未在文档中找到相关依据",不会编造答案</li>
      </ol>
      <template #footer>
        <div class="usage-footer">
          <el-button text type="info" @click="dismissForever">不再提示</el-button>
          <el-button type="primary" @click="closeUsage">我知道了</el-button>
        </div>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { FolderOpened } from '@element-plus/icons-vue'
import DocManager from './components/DocManager.vue'
import ChatPanel from './components/ChatPanel.vue'
import DocReader from './components/DocReader.vue'
import { useIsMobile } from './composables/useIsMobile'
import { readerDoc } from './composables/readerState'
import { usageVisible, closeUsage } from './composables/noticeState'

const { isMobile } = useIsMobile()
const docsVisible = ref(false)

// ===== 使用说明弹窗:首次访问弹出;文档库内「使用说明」按钮可随时点开查看;
//      「不再提示」写入 localStorage 后仅关闭自动弹出,手动点开不受影响 =====
// v2:加入空间码说明后升级 key,让已关闭过旧版提示的访客也能看到一次新说明
const NOTICE_KEY = 'rag-usage-notice-dismissed-v2'

onMounted(() => {
  if (localStorage.getItem(NOTICE_KEY) !== '1') {
    usageVisible.value = true
  }
})

function dismissForever() {
  localStorage.setItem(NOTICE_KEY, '1')
  closeUsage()
}
</script>

<style>
/* ===== 全局布局重置(必须非 scoped:html/body/#app 位于组件模板之外,
     scoped 样式无法作用到它们,否则页面高度链条断裂、无法铺满) ===== */
html, body, #app { height: 100%; margin: 0; }
body { overflow: hidden; }
</style>

<style scoped>
/* ===== 整体布局:浅色企业后台风格 ===== */
.app { height: 100%; background: #f5f7fa; }
.app-header {
  display: flex; align-items: center; gap: 10px;
  height: 52px; background: #fff; border-bottom: 1px solid #e4e7ed;
  padding: 0 16px;
}
.app-header--mobile { height: 46px; justify-content: center; position: relative; }
.app-header__docs { position: absolute; left: 8px; font-size: 14px; }
.app-title { margin: 0; font-size: 16px; color: #303133; }
.app-header--mobile .app-title { font-size: 15px; }
.app-subtitle { color: #909399; font-size: 12px; }
.app-body { height: calc(100% - 52px); }
.app-header--mobile ~ .app-body, .app-body--mobile { height: calc(100% - 46px); }
.app-sidebar {
  background: #fff; border-right: 1px solid #e4e7ed; overflow-y: auto;
}
.app-main { padding: 0; background: #fff; }
.app-drawer :deep(.el-drawer__body) { padding: 0; }

/* ===== 阅读模式分屏 ===== */
.main-split { display: flex; height: 100%; }
.main-split__reader { width: 45%; flex-shrink: 0; }
.main-split__chat { flex: 1; min-width: 0; }
@media (max-width: 768px) {
  /* 移动端:阅读器全屏,对话隐藏;关闭阅读器即回到对话 */
  .main-split__reader { width: 100%; }
  .main-split__chat--hidden { display: none; }
}

/* ===== 使用说明弹窗 ===== */
.usage-steps { margin: 0; padding-left: 20px; line-height: 2.1; font-size: 14px; color: #303133; }
.usage-steps li { margin-bottom: 4px; }
.usage-footer { display: flex; justify-content: space-between; align-items: center; }
@media (max-width: 768px) {
  .usage-steps { font-size: 13px; line-height: 1.9; }
}
</style>
