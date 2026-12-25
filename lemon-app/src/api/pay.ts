import { http } from '@/utils/request'

/** 金额单位都是分 */
export interface Plan {
  id: number
  name: string
  price: number
  /** 1 购买后有效 N 天 2 到固定日期为止 */
  validityType: number
  validDays: number | null
  expireDate: string | null
  /** 现在买的话到期时间 */
  expireAfterBuy: string
  /** false 时 reason 说明为什么不能买（如已有的有效期更晚） */
  available: boolean
  reason: string | null
}

export interface ModulePlans {
  moduleId: number
  moduleName: string
  /** 有在售套餐 */
  buyable: boolean
  /** 当前到期时间（没开通过 / 没登录为 null） */
  currentExpire: string | null
  active: boolean
  plans: Plan[]
}

/** wx.requestVirtualPayment 的参数；mock = true 是开发环境，不调微信 */
export interface PayParams {
  mode: string
  signData: string
  paySig: string
  signature: string
  mock: boolean
}

export interface RefundBrief {
  /** 0 待审核 1 退款中 2 已退款 3 已拒绝 4 退款失败 */
  status: number
  /** 1 用户申请 2 后台发起 3 苹果退款 */
  source: number
  reason: string | null
  amount: number
  rejectReason: string | null
  failReason: string | null
  createdAt: string
  refundedAt: string | null
}

export interface Order {
  orderNo: string
  moduleId: number
  moduleName: string
  planName: string
  amount: number
  paidAmount: number | null
  validityType: number
  validDays: number | null
  expireDate: string | null
  /** 0 待支付 1 已支付 2 已关闭 3 退款中 4 已退款 */
  status: number
  statusText: string
  /** 苹果支付：退款需向 Apple 申请 */
  apple: boolean
  createdAt: string
  paidAt: string | null
  /** 开通后的到期时间 */
  accessAfter: string | null
  refundAmount: number
  refund: RefundBrief | null
  canRefund: boolean
  refundDeadline: string | null
  /** 不能申请退款的原因 */
  refundHint: string | null
}

export const getPlans = (moduleId: number) => http.get<ModulePlans>(`/modules/${moduleId}/plans`)
export const createOrder = (data: { planId: number; wxCode: string; platform?: string }) =>
  http.post<{ orderNo: string; payParams: PayParams }>('/orders', data)
/** 我的订单的分类：全部（不含已取消）/ 待支付 / 已支付 / 退款 */
export type OrderTab = 'all' | 'pending' | 'paid' | 'refund'
export const listOrders = (pageNum = 1, tab: OrderTab = 'all') =>
  http.get<{ list: Order[]; total: number }>('/orders', { pageNum, pageSize: 20, tab })
/** 取消支付或支付失败后关闭这笔待支付的单（后端先向微信确认没付款）；errCode、errMsg 是 wx.requestVirtualPayment 返回的错误码和原始报错 */
export const closeOrder = (orderNo: string, errCode?: number, errMsg?: string) =>
  http.post<void>(`/orders/${orderNo}/close`, errCode != null ? { errCode, errMsg } : {})
export const getOrder = (orderNo: string, sync = false) =>
  http.get<Order>(`/orders/${orderNo}`, sync ? { sync: true } : undefined)
export const applyRefund = (orderNo: string, reason: string) => http.post<void>(`/orders/${orderNo}/refund`, { reason })
export const cancelRefund = (orderNo: string) => http.post<void>(`/orders/${orderNo}/refund/cancel`)
export const mockPay = (orderNo: string) => http.post<void>(`/orders/${orderNo}/mock-pay`)

/** 分 → 元（19.9、1、0.05） */
export const yuan = (fen: number | null | undefined) =>
  fen == null ? '-' : (fen / 100).toFixed(2).replace(/\.?0+$/, '')

export const validityText = (p: { validityType: number; validDays: number | null; expireDate: string | null }) =>
  p.validityType === 1 ? `${p.validDays} 天` : `至 ${p.expireDate}`
