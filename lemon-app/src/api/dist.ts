import { ApiError, http } from '@/utils/request'
import { getToken } from '@/utils/auth'

/** 金额单位都是分 */
export interface DistTotals {
  /** 累计分成（已减去退款扣回） */
  commission: number
  withdrawn: number
  /** 审核中的提现 */
  reviewing: number
  /** 可提现余额（可能为负：提现后又有订单退款） */
  balance: number
  invited: number
  paidUsers: number
}
export interface Payee {
  /** 1 微信 2 支付宝 */
  method: number
  account: string
  realName: string | null
  qrcodeUrl: string | null
}
export interface DistMe {
  inviteCode: string
  /** 分成比例（%） */
  ratio: number
  totals: DistTotals
  /** 最低提现金额（分） */
  minWithdraw: number
  lastPayee: Payee | null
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
  status: number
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
export interface Withdrawal {
  id: number
  amount: number
  method: number
  account: string
  realName: string | null
  /** 0 审核中 1 已打款 2 未通过 */
  status: number
  rejectReason: string | null
  createdAt: string
  paidAt: string | null
}
interface Page<T> {
  list: T[]
  total: number
}

/** 不是分销用户时为 null（「我的」据此决定显示不显示分销中心） */
export const getDistMe = () => http.get<DistMe | null>('/dist/me')
export const listCommissions = (pageNum = 1) => http.get<Page<Commission>>('/dist/commissions', { pageNum, pageSize: 20 })
export const listInvitees = (pageNum = 1) => http.get<Page<Invitee>>('/dist/invitees', { pageNum, pageSize: 20 })
export const listWithdrawals = (pageNum = 1) => http.get<Page<Withdrawal>>('/dist/withdrawals', { pageNum, pageSize: 20 })
export const applyWithdraw = (data: { amount: number; method: number; account: string; realName?: string; qrcodeUrl?: string }) =>
  http.post<number>('/dist/withdrawals', data)

/** 下载自己的小程序码到临时文件（海报用）；env 跟当前小程序版本一致，扫出来打开同一个版本 */
export function downloadQrcode(env: string): Promise<string> {
  return new Promise((resolve, reject) => {
    uni.downloadFile({
      url: `${import.meta.env.VITE_API_BASE}/dist/qrcode?env=${env}`,
      header: { Authorization: `Bearer ${getToken()}` },
      success: (res) => (res.statusCode === 200 ? resolve(res.tempFilePath) : reject(new ApiError(res.statusCode, '小程序码获取失败'))),
      fail: (e) => reject(new ApiError(-1, e.errMsg)),
    })
  })
}

/** 上传收款码图片，返回地址 */
export function uploadPayeeImage(filePath: string): Promise<string> {
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url: `${import.meta.env.VITE_API_BASE}/dist/payee-image`,
      filePath,
      name: 'file',
      header: { Authorization: `Bearer ${getToken()}` },
      success: (res) => {
        try {
          const body = JSON.parse(res.data as string)
          if (body.code === 0) return resolve(body.data.url as string)
          uni.showToast({ title: body.msg || '上传失败', icon: 'none' })
          reject(new ApiError(body.code, body.msg))
        } catch {
          uni.showToast({ title: '上传失败', icon: 'none' })
          reject(new ApiError(-1, '上传失败'))
        }
      },
      fail: (e) => {
        uni.showToast({ title: '上传失败，请检查网络', icon: 'none' })
        reject(new ApiError(-1, e.errMsg))
      },
    })
  })
}

export const yuan = (fen: number | null | undefined) =>
  fen == null ? '-' : (fen / 100).toFixed(2).replace(/\.?0+$/, '')
