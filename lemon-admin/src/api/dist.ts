import { http, type PageResult } from '@/utils/request'
import type { UserBrief } from './access'

/** 金额单位都是分 */
export interface Totals {
  /** 累计分成（已减去退款扣回） */
  commission: number
  withdrawn: number
  /** 审核中的提现 */
  reviewing: number
  /** 可提现余额（可能为负：已提现后又退款扣回） */
  balance: number
  invited: number
  paidUsers: number
}
export interface Distributor {
  id: number
  user: UserBrief | null
  inviteCode: string
  /** 分成比例（%） */
  ratio: number
  /** 1 启用 0 停用 */
  status: number
  remark: string | null
  totals: Totals
  createdAt: string
}
export interface Invitee {
  id: number
  name: string
  phone: string
  invitedAt: string
  paid: boolean
  commission: number
}
export interface Commission {
  id: number
  buyerName: string
  moduleName: string | null
  planName: string | null
  orderAmount: number
  ratio: number
  amount: number
  reversedAmount: number
  /** 1 有效 2 已全部扣回 */
  status: number
  createdAt: string
}
export interface Withdrawal {
  id: number
  user: UserBrief | null
  amount: number
  /** 1 微信 2 支付宝 */
  method: number
  account: string
  realName: string | null
  qrcodeUrl: string | null
  /** 0 待审核 1 已打款 2 已拒绝 */
  status: number
  adminName: string | null
  rejectReason: string | null
  transferNote: string | null
  /** 申请人当前余额 */
  balance: number
  createdAt: string
  reviewedAt: string | null
  paidAt: string | null
}

export const pageDistributors = (params: { pageNum: number; pageSize: number; keyword?: string; status?: number }) =>
  http.get<PageResult<Distributor>>('/distributors', params)
export const getDistributor = (id: number) => http.get<Distributor>(`/distributors/${id}`)
export const createDistributor = (data: { userId: number; ratio: number; remark?: string }) =>
  http.post<number>('/distributors', data)
export const updateDistributor = (id: number, data: { ratio?: number; status?: number; remark?: string | null }) =>
  http.put<void>(`/distributors/${id}`, data)
export const distributorInvitees = (id: number, pageNum = 1) =>
  http.get<PageResult<Invitee>>(`/distributors/${id}/invitees`, { pageNum, pageSize: 20 })
export const distributorCommissions = (id: number, pageNum = 1) =>
  http.get<PageResult<Commission>>(`/distributors/${id}/commissions`, { pageNum, pageSize: 20 })

export const pageWithdrawals = (params: { pageNum: number; pageSize: number; keyword?: string; status?: number }) =>
  http.get<PageResult<Withdrawal>>('/withdrawals', params)
export const pendingWithdrawalCount = () => http.get<number>('/withdrawals/pending-count')
export const markWithdrawalPaid = (id: number, note?: string) => http.post<void>(`/withdrawals/${id}/paid`, { note })
export const rejectWithdrawal = (id: number, reason: string) => http.post<void>(`/withdrawals/${id}/reject`, { reason })

export const WITHDRAW_STATUS: Record<number, { label: string; type: 'warning' | 'success' | 'info' }> = {
  0: { label: '待审核', type: 'warning' },
  1: { label: '已打款', type: 'success' },
  2: { label: '已拒绝', type: 'info' },
}
export const methodText = (m: number) => (m === 2 ? '支付宝' : '微信')
