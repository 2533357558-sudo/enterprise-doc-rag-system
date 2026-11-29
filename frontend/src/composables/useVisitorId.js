import { ref } from 'vue'

const KEY = 'rag-visitor-id'

/**
 * 访客租户 ID:每个浏览器一个持久化 UUID(localStorage),
 * 文档库/检索/问答全部按此隔离——访客之间互不可见。
 * 后端接口通过 X-Visitor-Id 头(SSE 场景用 vid 查询参数)接收。
 */
let cached = null

export function getVisitorId() {
  if (cached) return cached
  let id = localStorage.getItem(KEY)
  if (!id) {
    id = (crypto.randomUUID ? crypto.randomUUID() : 'v-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10))
    localStorage.setItem(KEY, id)
  }
  cached = id
  return id
}

/** 供组件在 setup 中响应式使用 */
export function useVisitorId() {
  return ref(getVisitorId())
}

/** 重置本机身份:生成全新访客 ID(旧身份下的文档保留在旧身份名下,不随迁)。 */
export function resetVisitorId() {
  const id = (crypto.randomUUID ? crypto.randomUUID() : 'v-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10))
  localStorage.setItem(KEY, id)
  cached = null
  return id
}
