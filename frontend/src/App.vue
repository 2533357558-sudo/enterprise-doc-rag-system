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
        <ChatPanel />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref } from 'vue'
import { FolderOpened } from '@element-plus/icons-vue'
import DocManager from './components/DocManager.vue'
import ChatPanel from './components/ChatPanel.vue'
import { useIsMobile } from './composables/useIsMobile'

const { isMobile } = useIsMobile()
const docsVisible = ref(false)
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
</style>
