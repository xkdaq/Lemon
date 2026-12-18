import { http, type PageResult } from '@/utils/request'

/** 能登记发布的端。key：app:{小程序 id}（小程序或网页端）/ admin / server */
export interface ReleaseTarget {
  key: string
  target: 'app' | 'admin' | 'server'
  appId: number | null
  name: string
  /** mini 小程序 / web 网页端 / admin 管理后台 / server 后端 */
  kind: 'mini' | 'web' | 'admin' | 'server'
  /** 只有小程序有审核 */
  needsReview: boolean
}

export interface Release {
  id: number
  key: string
  target: string
  appId: number | null
  targetName: string
  version: string
  commitHash: string | null
  content: string | null
  status: number
  submittedAt: string | null
  reviewedAt: string | null
  releasedAt: string | null
  remark: string | null
  adminName: string | null
  createdAt: string
  /** 这个端当前线上的版本 */
  online: boolean
}

export interface TargetSummary {
  target: ReleaseTarget
  online: Release | null
  /** 审核中 / 审核通过待发布 */
  pending: Release[]
  lastVersion: string | null
}

export interface ReleaseSave {
  target: string
  appId?: number | null
  version: string
  commitHash?: string
  content?: string
  status: number
  /** 留空按状态自动填当前时间 */
  submittedAt?: string | null
  reviewedAt?: string | null
  releasedAt?: string | null
  remark?: string
}

export const ST = { REVIEWING: 1, APPROVED: 2, RELEASED: 3, REJECTED: 4, WITHDRAWN: 5, ROLLED_BACK: 6 } as const

export const STATUS: Record<number, { text: string; type: 'primary' | 'success' | 'warning' | 'danger' | 'info' }> = {
  1: { text: '审核中', type: 'warning' },
  2: { text: '审核通过', type: 'primary' },
  3: { text: '已发布', type: 'success' },
  4: { text: '未通过', type: 'danger' },
  5: { text: '已撤回', type: 'info' },
  6: { text: '已回退', type: 'info' },
}

export const KIND_TEXT: Record<ReleaseTarget['kind'], string> = { mini: '小程序', web: '网页端', admin: '管理后台', server: '后端' }

export const getReleaseSummary = () => http.get<TargetSummary[]>('/releases/summary')
export const pageReleases = (params: { pageNum: number; pageSize: number; key?: string; status?: number }) =>
  http.get<PageResult<Release>>('/releases', params)
export const createRelease = (data: ReleaseSave) => http.post<number>('/releases', data)
export const updateRelease = (id: number, data: ReleaseSave) => http.put<void>(`/releases/${id}`, data)
export const changeReleaseStatus = (id: number, status: number, remark?: string) =>
  http.put<void>(`/releases/${id}/status`, { status, remark })
export const deleteRelease = (id: number) => http.delete<void>(`/releases/${id}`)
