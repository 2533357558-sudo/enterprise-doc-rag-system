import { ref } from 'vue'

/** 全局阅读状态:当前正在阅读的文档(null=未开启阅读模式) */
export const readerDoc = ref(null)

export function openReader(doc) {
  readerDoc.value = doc
}

export function closeReader() {
  readerDoc.value = null
}
