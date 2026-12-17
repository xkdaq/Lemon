import { ref } from 'vue'

/** 科目标签颜色（克制低饱和度色板） */
const SUBJECT_COLORS: Record<string, string> = {
  马原: '#9e473c',
  毛概: '#9a6b24',
  习思想: '#a8532a',
  史纲: '#6d5841',
  思法: '#3c7352',
  时政: '#3b648f',
}
export const subjectColor = (s: string | null) => SUBJECT_COLORS[s ?? ''] ?? '#7c827c'

/** “遮住答案”开关：四个页面共用，记在本地 */
const HIDE_KEY = 'recite.hideAnswer'
export function useHideAnswer() {
  const hide = ref<boolean>(!!uni.getStorageSync(HIDE_KEY))
  const revealed = ref<Record<string, boolean>>({})
  function toggleHide() {
    hide.value = !hide.value
    revealed.value = {}
    uni.setStorageSync(HIDE_KEY, hide.value ? 1 : '')
  }
  /** 该答案当前是否被遮住 */
  const hidden = (key: string) => hide.value && !revealed.value[key]
  function reveal(key: string) {
    if (hide.value) revealed.value = { ...revealed.value, [key]: !revealed.value[key] }
  }
  return { hide, toggleHide, hidden, reveal, revealed }
}
