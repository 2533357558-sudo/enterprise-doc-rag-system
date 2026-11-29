import { ref, onMounted, onBeforeUnmount } from 'vue'

/**
 * 响应式断点:视口 < 768px 视为移动端(ios/Android 手机浏览器)。
 * 桌面端保持侧边栏布局,移动端切换为抽屉布局。
 */
export function useIsMobile() {
  const isMobile = ref(false)
  const query = window.matchMedia('(max-width: 768px)')

  const update = () => { isMobile.value = query.matches }

  onMounted(() => {
    update()
    query.addEventListener('change', update)
  })
  onBeforeUnmount(() => query.removeEventListener('change', update))

  return { isMobile }
}
