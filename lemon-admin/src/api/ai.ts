import { http, request, type PageResult } from '@/utils/request'

/** AI 解析：内容管理（超级管理员和录题员）、统计费用（超级管理员） */
export interface AiRow {
  id: number
  questionId: number
  questionType: number | null
  /** 题干纯文本预览 */
  stemText: string | null
  questionExists: boolean
  bankId: number | null
  bankName: string | null
  chapterName: string | null
  content: string
  model: string | null
  /** 1 AI 生成 2 管理员修改过 */
  source: number
  /** AI 认为标准答案可能有误 */
  doubt: number
  editedBy: string | null
  viewCount: number
  createdAt: string
  updatedAt: string
}

export interface AiDetail {
  /** 还没生成过时为空 */
  id: number | null
  questionId: number
  questionType: number
  stem: string
  options: { key: string; content: string }[]
  answer: string | null
  analysis: string | null
  bankName: string | null
  chapterName: string | null
  content: string | null
  model: string | null
  source: number | null
  doubt: number | null
  editedBy: string | null
  viewCount: number | null
  updatedAt: string | null
}

export interface AiQuery {
  pageNum: number
  pageSize: number
  moduleId?: number
  bankId?: number
  keyword?: string
  source?: number
  doubt?: number
  sort?: string
}

export const AI_SOURCE = { AI: 1, EDITED: 2 } as const

export const pageAi = (params: AiQuery) => http.get<PageResult<AiRow>>('/ai-analyses', params)
export const getAi = (questionId: number) => http.get<AiDetail>(`/ai-analyses/questions/${questionId}`)
export const updateAi = (questionId: number, content: string, doubt?: number) =>
  http.put<AiDetail>(`/ai-analyses/questions/${questionId}`, { content, doubt })
/** 重新生成：同步调用 DeepSeek，一般 10~30 秒 */
export const regenerateAi = (questionId: number) =>
  request<AiDetail>({ url: `/ai-analyses/questions/${questionId}/regenerate`, method: 'post', timeout: 150000 })
export const deleteAi = (questionIds: number[]) => http.post<void>('/ai-analyses/delete', { questionIds })

// ---- 统计 ----
export interface AiDay {
  date: string
  /** 打开 AI 解析的次数 */
  views: number
  viewUsers: number
  /** 其中直接用缓存的次数 */
  cachedViews: number
  /** 调用 DeepSeek 次数（含失败、含管理员重新生成） */
  calls: number
  failed: number
  adminCalls: number
  inputTokens: number
  cachedInputTokens: number
  outputTokens: number
  /** 元 */
  cost: number
}

export interface AiStats {
  enabled: boolean
  model: string
  analysisCount: number
  editedCount: number
  doubtCount: number
  bankCount: number
  todayCost: number
  monthCost: number
  totalCost: number
  /** 区间内用过 AI 解析的人数 */
  periodUsers: number
  days: AiDay[]
}

export const getAiStats = (days: number) => http.get<AiStats>('/stats/ai', { days })
