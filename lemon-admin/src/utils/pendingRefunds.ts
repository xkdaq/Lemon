import { ref } from 'vue'
import { pendingRefundCount } from '@/api/pay'

/** 待审核退款数（菜单「退款申请」的角标）；登录后、切换页面、处理完申请时刷新 */
export const pendingRefunds = ref(0)

let last = 0

export async function refreshPendingRefunds(force = true) {
  const now = Date.now()
  if (!force && now - last < 60_000) return
  last = now
  try {
    pendingRefunds.value = await pendingRefundCount()
  } catch {
    // 角标失败不影响页面
  }
}
