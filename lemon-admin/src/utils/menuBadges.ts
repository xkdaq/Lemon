import { reactive } from 'vue'
import { pendingRefundCount } from '@/api/pay'
import { pendingWithdrawalCount } from '@/api/dist'

/** 菜单角标：待审核退款、待审核提现。登录后、切换页面（最多每分钟一次）、处理完申请时刷新 */
export const badges = reactive({ refunds: 0, withdrawals: 0 })
export type BadgeKey = keyof typeof badges

let last = 0

export async function refreshBadges(force = true) {
  const now = Date.now()
  if (!force && now - last < 60_000) return
  last = now
  const [r, w] = await Promise.allSettled([pendingRefundCount(), pendingWithdrawalCount()])
  // 角标失败不影响页面
  if (r.status === 'fulfilled') badges.refunds = r.value
  if (w.status === 'fulfilled') badges.withdrawals = w.value
}
