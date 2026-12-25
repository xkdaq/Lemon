import { download, http, type PageResult } from '@/utils/request'
import type { UserBrief } from './access'

/** 金额单位都是分 */

// ---- 套餐 ----
export interface Plan {
  id: number
  moduleId: number
  name: string
  price: number
  /** 1 购买后有效 N 天 2 到固定日期为止 */
  validityType: number
  validDays: number | null
  expireDate: string | null
  wxProductId: string
  /** 1 上架 0 下架 */
  status: number
  sort: number
  soldCount: number
  /** 固定日期套餐已过了到期日（用户端不再显示） */
  expired: boolean
}
export interface ModulePlans {
  moduleId: number
  moduleName: string
  free: boolean
  payEnabled: boolean
  plans: Plan[]
}
export interface PlanSave {
  name: string
  price: number
  validityType: number
  validDays?: number
  expireDate?: string
  wxProductId: string
  status: number
  sort?: number
}
export const getModulePlans = (moduleId: number) => http.get<ModulePlans>(`/modules/${moduleId}/plans`)
export const createPlan = (moduleId: number, data: PlanSave) => http.post<number>(`/modules/${moduleId}/plans`, data)
export const updatePlan = (id: number, data: PlanSave) => http.put<void>(`/plans/${id}`, data)
export const deletePlan = (id: number) => http.delete<void>(`/plans/${id}`)
export const setPayEnabled = (moduleId: number, enabled: boolean) =>
  http.put<void>(`/modules/${moduleId}/pay-enabled`, { enabled })

// ---- 订单 ----
export interface Order {
  id: number
  orderNo: string
  user: UserBrief | null
  moduleId: number
  moduleName: string | null
  planId: number
  planName: string
  amount: number
  paidAmount: number | null
  validityType: number
  validDays: number | null
  expireDate: string | null
  /** 下单设备：android / ios / windows / mac / devtools */
  platform: string | null
  /** 0 现网 1 沙箱 */
  env: number
  /** 0 待支付 1 已支付 2 已关闭 3 退款中 4 已退款 */
  status: number
  statusText: string
  /** 1 微信支付 2 苹果 */
  payChannel: number | null
  createdAt: string
  paidAt: string | null
  wxOrderNo: string | null
  wxTransactionId: string | null
  accessBefore: string | null
  accessAfter: string | null
  refundAmount: number
  refundedAt: string | null
  closedAt: string | null
  closeReason: string | null
  /** 支付失败时微信返回的原始报错 */
  failMsg: string | null
  openid: string
  hasPendingRefund: boolean
  /** 在哪个小程序下的单（显示名称；没记 AppID 的老单算默认小程序） */
  appName: string | null
}
export interface OrderQuery {
  pageNum: number
  pageSize: number
  keyword?: string
  moduleId?: number
  status?: number
  payChannel?: number
  from?: string
  to?: string
}
export interface Refund {
  id: number
  orderId: number
  orderNo: string | null
  refundNo: string
  user: UserBrief | null
  moduleName: string | null
  planName: string | null
  /** 订单实付金额 */
  orderAmount: number
  /** 1 用户申请 2 后台发起 3 苹果退款 */
  source: number
  reason: string | null
  amount: number
  /** 0 待审核 1 退款中 2 已退款 3 已拒绝 4 退款失败 5 已撤销 */
  status: number
  adminName: string | null
  rejectReason: string | null
  failReason: string | null
  wxRefundId: string | null
  paidAt: string | null
  createdAt: string
  reviewedAt: string | null
  refundedAt: string | null
}
export interface OrderCommission {
  distributorUserId: number
  distributorName: string
  inviteCode: string | null
  ratio: number
  amount: number
  reversedAmount: number
}
export interface OrderDetail {
  order: Order
  refunds: Refund[]
  /** 这笔订单给邀请人的分成，没有为 null */
  commission: OrderCommission | null
}
export interface Summary {
  todayAmount: number
  todayCount: number
  yesterdayAmount: number
  yesterdayCount: number
  monthAmount: number
  monthCount: number
  monthRefund: number
  monthLimit: number
  pendingRefunds: number
}
export const pageOrders = (params: OrderQuery) => http.get<PageResult<Order>>('/orders', params)
export const orderSummary = () => http.get<Summary>('/orders/summary')
export const exportOrders = (params: Omit<OrderQuery, 'pageNum' | 'pageSize'>) => download('/orders/export', params, '订单.csv')
export const getOrder = (id: number) => http.get<OrderDetail>(`/orders/${id}`)
export const syncOrder = (id: number) => http.post<OrderDetail>(`/orders/${id}/sync`)
export const refundOrder = (id: number, data: { amount?: number; remark?: string }) => http.post<void>(`/orders/${id}/refund`, data)

// ---- 退款 ----
export interface RefundQuery {
  pageNum: number
  pageSize: number
  keyword?: string
  status?: number
}
export const pageRefunds = (params: RefundQuery) => http.get<PageResult<Refund>>('/refunds', params)
export const pendingRefundCount = () => http.get<number>('/refunds/pending-count')
export const approveRefund = (id: number, amount?: number) => http.post<void>(`/refunds/${id}/approve`, { amount })
export const rejectRefund = (id: number, reason: string) => http.post<void>(`/refunds/${id}/reject`, { reason })

// ---- 显示 ----
export const yuan = (fen: number | null | undefined) => (fen == null ? '-' : (fen / 100).toFixed(2).replace(/\.?0+$/, ''))
export const ORDER_STATUS: Record<number, { label: string; type: 'warning' | 'success' | 'info' | 'danger' | 'primary' }> = {
  0: { label: '待支付', type: 'warning' },
  1: { label: '已支付', type: 'success' },
  2: { label: '已关闭', type: 'info' },
  3: { label: '退款中', type: 'primary' },
  4: { label: '已退款', type: 'danger' },
}
export const REFUND_STATUS: Record<number, { label: string; type: 'warning' | 'success' | 'info' | 'danger' | 'primary' }> = {
  0: { label: '待审核', type: 'warning' },
  1: { label: '退款中', type: 'primary' },
  2: { label: '已退款', type: 'success' },
  3: { label: '已拒绝', type: 'info' },
  4: { label: '退款失败', type: 'danger' },
  5: { label: '已撤销', type: 'info' },
}
export const REFUND_SOURCE: Record<number, string> = { 1: '用户申请', 2: '后台发起', 3: '苹果退款' }
export const channelText = (o: Pick<Order, 'payChannel' | 'platform'>) =>
  o.payChannel === 2 ? '苹果' : o.payChannel === 1 ? '微信支付' : o.platform === 'ios' ? 'iOS' : '—'
export const validityText = (p: { validityType: number; validDays: number | null; expireDate: string | null }) =>
  p.validityType === 1 ? `${p.validDays} 天` : `至 ${p.expireDate}`
