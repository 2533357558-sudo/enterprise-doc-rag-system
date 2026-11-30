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
          <el-tag v-if="!isMine(row)" type="info" size="small">共享</el-tag>
          <el-tag v-else-if="row.encodingIssue" type="warning" size="small">编码可疑</el-tag>
          <el-tag v-else type="success" size="small">正常</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="134">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="openReader(row)">阅读</el-button>
          <el-button size="small" text type="primary" @click="download(row)">下载</el-button>
          <el-button v-if="isMine(row)" size="small" text type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 空间码:我的空间码(分享给他人合并共享)+ 加入/解绑 -->
    <div class="space-code">
      <div class="space-code__row">
        <span class="space-code__label">空间码</span>
        <el-input v-model="spaceCode" size="small" class="space-code__input" readonly @focus="copyCode" />
        <el-button size="small" text @click="copyCode">复制</el-button>
      </div>
      <div class="space-code__row">
        <template v-if="joinedCode">
          <el-tag size="small" type="success" class="space-code__joined">已加入 {{ joinedCode }} · {{ memberCount }} 人</el-tag>
          <el-button size="small" text type="warning" @click="leaveSpace">解绑</el-button>
        </template>
        <template v-else>
          <el-button size="small" text type="primary" @click="bindCode">绑定空间</el-button>
          <span class="space-code__hint">把你的空间码发给他人,对方绑定后文档库合并共享</span>
        </template>
      </div>
      <div v-if="joinedCode" class="space-code__hint">共享中:可看可问所有成员文档,删除仅限自己上传的</div>
      <div class="space-code__row">
        <el-button size="small" text type="info" @click="resetIdentity">重置本机身份</el-button>
        <span class="space-code__hint space-code__hint--inline">生成全新身份(旧身份下的文档不随迁)</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import { getVisitorId, resetVisitorId } from '../composables/useVisitorId'
import { openReader } from '../composables/readerState'
import { openUsage } from '../composables/noticeState'

const docs = ref([])
const uploading = ref(false)
const progress = ref(0)
const spaceCode = ref(getVisitorId())
const myVid = getVisitorId()
const joinedCode = ref('')
const memberCount = ref(0)

const WHITELIST = ['pdf', 'doc', 'docx', 'xlsx', 'pptx', 'md', 'txt']

/** 文档是否自己上传(共享空间里他人文档带「共享」标签且不可删除) */
function isMine(row) {
  return !row.tenantId || row.tenantId === myVid
}

async function copyCode() {
  try {
    await navigator.clipboard.writeText(spaceCode.value)
    ElMessage.success('空间码已复制')
  } catch {
    ElMessage.info('空间码:' + spaceCode.value)
  }
}

/** 绑定空间码:加入共享空间(文档库合并;解绑后自己上传的文档保留,他人的消失) */
async function bindCode() {
  try {
    const { value } = await ElMessageBox.prompt(
      '输入对方分享给你的空间码,绑定后你们的文档库合并共享',
      '绑定空间', {
        confirmButtonText: '绑定', cancelButtonText: '取消',
        inputPattern: /^[A-Za-z0-9_-]{8,64}$/,
        inputErrorMessage: '空间码格式不正确(8-64 位字母数字)'
      })
    await fetch('/api/space/join', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Visitor-Id': myVid },
      body: JSON.stringify({ code: value })
    }).then(r => {
      if (!r.ok) return r.text().then(t => { throw new Error(parseErr(t)) })
      return r.json()
    })
    ElMessage.success('已加入共享空间,文档库已合并')
    await refreshAll()
  } catch (e) {
    if (e && e.message) ElMessage.error(e.message)
  }
}

/** 解绑:退出共享空间,恢复自己的文档库 */
async function leaveSpace() {
  try {
    await ElMessageBox.confirm('解绑后将只显示自己上传的文档,确定解绑?', '解绑空间', { type: 'warning' })
  } catch { return }
  try {
    await fetch('/api/space/leave', { method: 'POST', headers: { 'X-Visitor-Id': myVid } })
    ElMessage.success('已解绑,恢复自己的文档库')
    await refreshAll()
  } catch (e) {
    ElMessage.error('解绑失败')
  }
}

function parseErr(text) {
  try { return JSON.parse(text).message || text } catch { return text }
}

/** 重置本机身份:生成全新身份码并刷新;之后绑定对方空间即成为独立成员,互删被拦截 */
async function resetIdentity() {
  try {
    await ElMessageBox.confirm(
      '将为本机生成全新身份码并刷新页面。本机之前上传的文档会留在旧身份名下,不会迁移过来;重置后绑定对方空间,两台设备互为独立成员,互相不能删除对方的文档。确定重置?',
      '重置本机身份', { type: 'warning', confirmButtonText: '重置', cancelButtonText: '取消' })
  } catch { return }
  resetVisitorId()
  location.reload()
}

/** 刷新空间信息 + 文档列表 */
async function refreshAll() {
  await Promise.all([loadSpaceInfo(), load()])
}

/** 拉取共享空间信息(加入状态/人数) */
async function loadSpaceInfo() {
  try {
    const resp = await fetch('/api/space/info', {
      headers: { 'X-Visitor-Id': myVid }
    })
    const r = await resp.json()
    joinedCode.value = r.joinedCode || ''
    memberCount.value = r.memberCount || 0
  } catch {
    /* 空间信息加载失败不阻塞主流程 */
  }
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
        ElMessage.success(`入库完成:${r.chunkCount} 个分块(v${r.docVersion})${r.encodingIssue ? ',注意:编码可疑' : ''}${joinedCode.value ? ',已共享给空间成员' : ''}`)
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

/** 下载原文件:浏览器原生触发(带 vid 参数,空间内/外可见范围的文档均可下载) */
function download(row) {
  const a = document.createElement('a')
  a.href = '/api/docs/' + row.docId + '/download?vid=' + encodeURIComponent(myVid)
  a.download = row.docName || ''
  document.body.appendChild(a)
  a.click()
  a.remove()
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

onMounted(() => { load(); loadSpaceInfo() })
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
  margin-top: 14px; padding-top: 10px; border-top: 1px dashed #e4e7ed;
  font-size: 12px; color: #909399;
}
.space-code__row {
  display: flex; align-items: center; gap: 6px; flex-wrap: wrap;
  margin-bottom: 6px;
}
.space-code__label { flex-shrink: 0; }
.space-code__input { flex: 1; }
.space-code__joined { max-width: 100%; overflow: hidden; text-overflow: ellipsis; }
.space-code__hint { display: block; margin-top: 4px; color: #a8abb2; line-height: 1.6; }
.space-code__hint--inline { margin-top: 0; }
</style>
