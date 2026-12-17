import { request } from '@/utils/request'

/**
 * AI 解析：做题页里已经能看答案的选择题，点「AI解析」由 DeepSeek 生成（同一道题只生成一次，所有人共用）。
 * 先 openAi；status 为 generating 时每秒 pollAi 一次取最新内容，直到 done / failed。
 * 错误由弹框自己显示（quiet），不弹 toast。
 */
export interface AiResult {
  /** done 已生成 / generating 生成中（content 为已生成的部分）/ failed 失败 */
  status: 'done' | 'generating' | 'failed'
  content?: string | null
  error?: string | null
}

export const openAi = (sessionId: number, questionId: number) =>
  request<AiResult>('POST', '/ai-analysis', { sessionId, questionId }, { quiet: true })
export const pollAi = (sessionId: number, questionId: number) =>
  request<AiResult>('GET', '/ai-analysis', { sessionId, questionId }, { quiet: true })
