<template>
  <div class="doc-reader">
    <div class="doc-reader__header">
      <span class="doc-reader__title" :title="doc.docName">📄 {{ doc.docName }}</span>
      <el-button size="small" text @click="closeReader">✕ 关闭</el-button>
    </div>
    <div class="doc-reader__body">
      <!-- PDF:浏览器原生内嵌预览(iframe 无法带请求头,访客 ID 走 vid 参数) -->
      <iframe
        v-if="isPdf"
        class="doc-reader__frame"
        :src="'/api/docs/' + doc.docId + '/file?vid=' + encodeURIComponent(vid)"
        title="文档预览"
      />
      <!-- 其他格式:文本阅读模式(用已解析的块内容渲染) -->
      <div v-else class="doc-reader__text" v-loading="loading">
        <div v-for="(block, i) in blocks" :key="i" class="doc-reader__block">{{ block }}</div>
        <el-empty v-if="!loading && blocks.length === 0" description="暂无解析内容" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { closeReader } from '../composables/readerState'
import { getVisitorId } from '../composables/useVisitorId'

const props = defineProps({
  doc: { type: Object, required: true }
})

const vid = getVisitorId()
const blocks = ref([])
const loading = ref(false)

const isPdf = computed(() => (props.doc.docName || '').toLowerCase().endsWith('.pdf'))

async function loadText() {
  loading.value = true
  try {
    const resp = await fetch('/api/docs/' + props.doc.docId + '/text', {
      headers: { 'X-Visitor-Id': vid }
    })
    if (!resp.ok) throw new Error('加载失败')
    blocks.value = await resp.json()
  } catch (e) {
    ElMessage.error('阅读内容加载失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => { if (!isPdf.value) loadText() })
watch(isPdf, (v) => { if (!v) loadText() })
</script>

<style scoped>
.doc-reader {
  height: 100%; display: flex; flex-direction: column;
  border-right: 1px solid #e4e7ed; background: #fafafa; min-width: 0;
}
.doc-reader__header {
  display: flex; align-items: center; justify-content: space-between;
  padding: 8px 12px; border-bottom: 1px solid #e4e7ed; background: #fff;
}
.doc-reader__title { font-size: 13px; color: #303133; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.doc-reader__body { flex: 1; overflow: hidden; position: relative; }
.doc-reader__frame { width: 100%; height: 100%; border: none; }
.doc-reader__text { height: 100%; overflow-y: auto; padding: 14px 16px; }
.doc-reader__block {
  font-size: 14px; line-height: 1.8; color: #303133;
  padding: 10px 0; border-bottom: 1px dashed #e4e7ed; white-space: pre-wrap;
}
</style>
