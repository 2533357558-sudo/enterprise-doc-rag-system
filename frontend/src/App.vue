<template>
  <el-container class="app">
    <el-header class="app-header">
      <h2 class="app-title">企业文档智能问答系统</h2>
      <span class="app-subtitle">检索增强问答 · 答案溯源</span>
    </el-header>
    <el-container class="app-body">
      <!-- 左侧:文档库侧边栏(280px) -->
      <el-aside width="280px" class="app-sidebar">
        <DocManager />
      </el-aside>
      <!-- 右侧:主聊天区域,占满剩余宽度 -->
      <el-main class="app-main">
        <ChatPanel />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import DocManager from './components/DocManager.vue'
import ChatPanel from './components/ChatPanel.vue'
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
  display: flex; align-items: center; gap: 12px;
  height: 52px; background: #fff; border-bottom: 1px solid #e4e7ed;
}
.app-title { margin: 0; font-size: 16px; color: #303133; }
.app-subtitle { color: #909399; font-size: 12px; }
.app-body { height: calc(100% - 52px); }
.app-sidebar {
  background: #fff; border-right: 1px solid #e4e7ed; overflow-y: auto;
}
.app-main { padding: 0; background: #fff; }
</style>
