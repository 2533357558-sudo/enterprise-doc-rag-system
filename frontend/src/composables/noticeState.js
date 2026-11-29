import { ref } from 'vue'

/** 全局使用说明弹窗状态(首次访问自动弹,文档库内可随时点开查看) */
export const usageVisible = ref(false)

export function openUsage() {
  usageVisible.value = true
}

export function closeUsage() {
  usageVisible.value = false
}
