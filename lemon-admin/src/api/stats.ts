import { http } from '@/utils/request'

/** 数据统计 */
export interface DayStat {
  date: string
  newUsers: number
  /** 当天用过用户端的登录用户 */
  activeUsers: number
  answerCount: number
  answerUsers: number
  /** 客观题正确率 %，没有判题作答为 null */
  correctRate: number | null
  activations: number
  newNotes: number
}

/** 注册日留存：注册后第 N 天仍活跃的人数，还没到那一天为 null */
export interface Retention {
  date: string
  newUsers: number
  d1: number | null
  d3: number | null
  d7: number | null
}

/** 成本：AI 费用（元）和已提交的短信条数；短信费用 = 条数 × smsPrice */
export interface CostDay {
  date: string
  aiCost: number
  aiCalls: number
  sms: number
}
export interface CostSum {
  aiCost: number
  sms: number
}
export interface CostStats {
  /** 短信单价（元 / 条），系统参数里没填为 null */
  smsPrice: number | null
  /** 短信剩余条数（系统参数 sms.remaining，每成功发一条减 1），没填为 null */
  smsRemaining: number | null
  /** 剩余降到多少条时飞书告警 */
  smsAlertThreshold: number
  today: CostSum
  month: CostSum
  /** 近 N 天合计（和 days 同一区间） */
  period: CostSum
  total: CostSum
  days: CostDay[]
}

export const getTrend = (days: number) => http.get<DayStat[]>('/stats/trend', { days })
export const getRetention = (days: number) => http.get<Retention[]>('/stats/retention', { days })
export const getCost = (days: number) => http.get<CostStats>('/stats/cost', { days })
