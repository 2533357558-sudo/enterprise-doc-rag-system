<template>
  <div class="doc-manager">
    <div class="doc-manager__head">
      <h3 class="doc-manager__title">文档库</h3>
      <el-button size="small" text type="primary" @click="openUsage">使用说明</el-button>
    </div>

    <!-- ===== 拖拽上传(白名单 + 进度 + 重复检测) =====
     后端接口:POST /api/docs/upload(multipart,字段名 file)
     返回:{ docName, chunkCount, docVersion, unchanged, encodingIssue }
     重复文件检测由后端按内容哈希完成,unchanged=true 时前端提示跳过 -->
    <el-upload
      drag
      class="doc-upload"
      :show-file-list="false"
      :http-request="doUpload"
      :before-upload="beforeUpload"
      accept=".pdf,.doc,.docx,.xlsx,.pptx,.md,.txt"
    >
      <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
      <div class="el-upload__text">拖拽文件到此处,或<em>点击上传</em></div>
      <template #tip>
        <div class="el-upload__tip">PDF / Word / Excel / PPT / Markdown / 文本,≤ 50MB</div>
      </template>
    </el-upload>

    <el-progress v-if="uploading" :percentage="progress" :stroke-width="6" class="doc-progress" />

    <!-- ===== 文档列表:名称 / 分块数 / 版本 / 状态 / 删除 =====
     后端接口:GET /api/docs、DELETE /api/docs/{docId} -->
    <el-table :data="docs" size="small" class="doc-table" max-height="430">
      <el-table-column prop="docName" label="文档" show-overflow-tooltip min-width="110" />
      <el-table-column prop="chunkCount" label="分块" width="50" />
      <el-table-column prop="docVersion" label="版本" width="48">
        <template #default="{ row }">v{{ row.docVersion }}</template>
      </el-table-column>
      <el-table-column label="状态" width="66">
        <template #default="{ row }">
          <el-tag v-if="row.encodingIssue" type="warning" size="small">编码可疑</el-tag>
          <el-tag v-else type="success" size="small">正常</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="92">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="openReader(row)">阅读</el-button>
          <el-button size="small" text type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 空间码:跨设备找回本访客空间(换浏览器输入同码即可回到同一文档库) -->
    <div class="space-code">
      <span class="space-code__label">空间码</span>
      <el-input v-model="spaceCode" size="small" class="space-code__input" readonly @focus="copyCode" />
      <el-button size="small" text @click="copyCode">复制</el-button>
      <el-button size="small" text type="primary" @click="bindCode">绑定其他空间</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import { getVisitorId } from '../composables/useVisitorId'
import { openReader } from '../composables/readerState'
import { openUsage } from '../composables/noticeState'

const docs = ref([])
const uploading = ref(false)
const progress = ref(0)
const spaceCode = ref(getVisitorId())

const WHITELIST = ['pdf', 'doc', 'docx', 'xlsx', 'pptx', 'md', 'txt']

async function copyCode() {
  try {
    await navigator.clipboard.writeText(spaceCode.value)
    ElMessage.success('空间码已复制')
  } catch {
    ElMessage.info('空间码:' + spaceCode.value)
  }
}

/** 绑定其他空间码:输入已有的空间码,切换到那个访客空间(换设备找回文档库) */
async function bindCode() {
  try {
    const { value } = await ElMessageBox.prompt('输入要绑定的空间码', '绑定空间', {
      confirmButtonText: '绑定', cancelButtonText: '取消',
      inputPattern: /^[A-Za-z0-9_-]{8,64}$/,
      inputErrorMessage: '空间码格式不正确(8-64 位字母数字)'
    })
    localStorage.setItem('rag-visitor-id', value)
    location.reload()
  } catch { /* 用户取消 */ }
}

function extOf(name) {
  const i = name.lastIndexOf('.')
  return i < 0 ? '' : name.slice(i + 1).toLowerCase()
}

/** 前端白名单 + 大小校验(后端另有强制校验,双保险) */
function beforeUpload(file) {
  if (!WHITELIST.includes(extOf(file.name))) {
    ElMessage.error('不支持的文件格式: ' + file.name)
    return false
  }
  if (file.size > 50 * 1024 * 1024) {
    ElMessage.error('文件超过 50MB 限制')
    return false
  }
  return true
}

/** XHR 上传以获得实时进度;完成后按 unchanged 提示重复文件 */
function doUpload({ file }) {
  uploading.value = true
  progress.value = 0
  const form = new FormData()
  form.append('file', file)
  const xhr = new XMLHttpRequest()
  xhr.open('POST', '/api/docs/upload')
  xhr.setRequestHeader('X-Visitor-Id', getVisitorId())
  xhr.upload.onprogress = (e) => {
    if (e.lengthComputable) progress.value = Math.round((e.loaded / e.total) * 90)
  }
  xhr.onload = () => {
    uploading.value = false
    progress.value = 100
    setTimeout(() => (progress.value = 0), 1500)
    if (xhr.status === 200) {
      const r = JSON.parse(xhr.responseText)
      if (r.unchanged) {
        ElMessage.info('内容与库中版本一致,已跳过(重复文件)')
      } else {
        ElMessage.success(`入库完成:${r.chunkCount} 个分块(v${r.docVersion})${r.encodingIssue ? ',注意:编码可疑' : ''}`)
      }
      load()
    } else {
      ElMessage.error('上传失败: ' + (xhr.responseText || '').slice(0, 120))
    }
  }
  xhr.onerror = () => {
    uploading.value = false
    ElMessage.error('网络异常,上传失败')
  }
  xhr.send(form)
}

async function load() {
  try {
    const resp = await fetch('/api/docs', {
      headers: { 'X-Visitor-Id': getVisitorId() }
    })
    docs.value = await resp.json()
  } catch (e) {
    ElMessage.error('文档列表加载失败,请确认后端已启动')
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`删除《${row.docName}》的全部索引分块?`, '确认删除', { type: 'warning' })
  } catch { return }
  try {
    const resp = await fetch('/api/docs/' + row.docId, {
      method: 'DELETE',
      headers: { 'X-Visitor-Id': getVisitorId() }
    })
    const r = await resp.json()
    // 本地立即移除(后端已强制刷新索引,删除即刻生效;无需等重新拉列表)
    docs.value = docs.value.filter(d => d.docId !== row.docId)
    ElMessage.success(`已删除 ${r.deletedChunks} 个分块`)
  } catch (e) {
    ElMessage.error('删除失败')
  }
}

onMounted(load)
</script>

<style scoped>
.doc-manager { padding: 14px; }
.doc-manager__head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.doc-manager__title { margin: 0; font-size: 15px; color: #303133; }
.doc-upload { width: 100%; }
.doc-upload :deep(.el-upload-dragger) { padding: 18px 8px; }
.doc-progress { margin: 10px 0; }
.doc-table { margin-top: 12px; }
.space-code {
  display: flex; align-items: center; gap: 6px;
  margin-top: 14px; padding-top: 10px; border-top: 1px dashed #e4e7ed;
  font-size: 12px; color: #909399;
}
.space-code__label { flex-shrink: 0; }
.space-code__input { flex: 1; }
</style>
