import { http, request, type PageResult } from '@/utils/request'

export interface Dashboard {
  userTotal: number
  userToday: number
  activeToday: number
  answerToday: number
  questionTotal: number
  draftTotal: number
  riskPending: number
  modules: { moduleId: number; name: string; bankCount: number; questionCount: number }[]
}
export const getDashboard = () => http.get<Dashboard>('/dashboard')

// ---- 用户端用户 ----
export interface AppUser {
  id: number
  username: string | null
  /** 后台返回的都是脱敏号码（198****5659），完整号码用 getAppUserPhone 单独查看 */
  phone: string | null
  nickname: string | null
  avatar: string | null
  registerFrom: number
  /** 注册时所在的端（小程序管理里的 id）；老系统导入等为 null */
  registerAppId: number | null
  /** 最近使用的端 */
  lastAppId: number | null
  status: number
  lastLoginAt: string | null
  createdAt: string
}
/** registerAppId：注册来源（小程序管理里的 id），0 = 不知道 */
export const pageAppUsers = (params: { pageNum: number; pageSize: number; keyword?: string; status?: number; registerAppId?: number }) =>
  http.get<PageResult<AppUser>>('/app-users', params)
export const updateAppUserStatus = (id: number, status: number) => http.put<void>(`/app-users/${id}/status`, { status })
/** 修改密码：原密码失效、用户所有设备下线；mustChange = 用户用这个密码登录后要求修改 */
export const setAppUserPassword = (id: number, body: { password: string; mustChange: boolean }) =>
  http.put<void>(`/app-users/${id}/password`, body)
/** 完整手机号（每次查看都会记日志） */
export const getAppUserPhone = (id: number) => http.get<string>(`/app-users/${id}/phone`)

// ---- 用户详情 ----
export interface UserDetail {
  user: AppUser & {
    hasPassword: boolean
    /** 1 = 后台改过密码，用户登录后要求修改 */
    mustChangePassword: number | null
    inviterId: number | null
    invitedAt: string | null
  }
  inviter: { id: number; username: string | null; nickname: string | null; phone: string | null } | null
  /** distributor：是不是分销用户；inviteeCount：他邀请注册的人数 */
  dist: { distributor: boolean; status: number | null; inviteCode: string | null; inviteeCount: number }
  /** 绑定了微信的小程序 */
  wxBinds: { appId: number | null; appName: string; boundAt: string }[]
  study: {
    answerTotal: number
    questionTotal: number
    accuracy: number
    streakDays: number
    todayCount: number
    wrongCount: number
    favoriteCount: number
    noteCount: number
    activeDays: number
    lastActiveDay: string | null
  }
  /** 在线秒数：今天、近 7 天、近 30 天、累计；days 是最近 30 天每天 */
  online: { today: number; last7: number; last30: number; total: number; days: { date: string; seconds: number }[] }
  /** 已付款订单数、实付合计、退款合计（分） */
  orders: { paidCount: number; paidAmount: number; refundAmount: number }
  loginCount: number
}
export interface LoginRecord {
  id: number
  createdAt: string
  appId: number | null
  appName: string | null
  method: string
  ip: string | null
  platform: string | null
  os: string | null
  device: string | null
  client: string | null
  userAgent: string | null
}
export interface UserOrder {
  id: number
  orderNo: string
  moduleName: string | null
  planName: string
  amount: number
  paidAmount: number | null
  refundAmount: number | null
  status: number
  statusText: string
  /** 1 微信支付 2 苹果 */
  payChannel: number | null
  appName: string
  createdAt: string
  paidAt: string | null
}
export const getAppUserDetail = (id: number) => http.get<UserDetail>(`/app-users/${id}`)
export const pageAppUserLogins = (id: number, params: { pageNum: number; pageSize: number }) =>
  http.get<PageResult<LoginRecord>>(`/app-users/${id}/logins`, params)
export const listAppUserOrders = (id: number) => http.get<UserOrder[]>(`/app-users/${id}/orders`)

/** 秒数 → 「2 小时 5 分」「12 分」「不到 1 分」 */
export function duration(seconds: number) {
  if (!seconds) return '0'
  if (seconds < 60) return '不到 1 分'
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  return h ? `${h} 小时${m ? ` ${m} 分` : ''}` : `${m} 分`
}

/** 相对时间：刚刚 / 5 分钟前 / 3 小时前 / 昨天 / 3 天前 / 12-11 / 2025-12-11 */
export function relTime(s: string | null) {
  if (!s) return '-'
  const t = new Date(s.replace(' ', 'T'))
  if (Number.isNaN(t.getTime())) return s
  const diff = (Date.now() - t.getTime()) / 1000
  if (diff < 60) return '刚刚'
  if (diff < 3600) return `${Math.floor(diff / 60)} 分钟前`
  const today = new Date(new Date().toDateString()).getTime()
  if (t.getTime() >= today) return `${Math.floor(diff / 3600)} 小时前`
  const days = Math.ceil((today - t.getTime()) / 86400000)
  if (days === 1) return '昨天'
  if (days < 7) return `${days} 天前`
  return t.getFullYear() === new Date().getFullYear() ? s.slice(5, 10) : s.slice(0, 10)
}

// ---- 短信记录 ----
export interface SmsLog {
  id: number
  phone: string
  /** 1 验证码登录（旧） 2 设置密码（旧） 3 注册 4 找回密码 */
  scene: number
  /** 1 已提交 0 提交失败 2 未实际发送（开发环境） */
  status: number
  requestId: string | null
  error: string | null
  ip: string | null
  createdAt: string
}
export interface SmsDayCount {
  day: string
  total: number
  ok: number
  fail: number
}
export interface SmsStats {
  today: SmsDayCount
  last7: SmsDayCount
  last30: SmsDayCount
  /** 最近 30 天每天，按日期升序 */
  days: SmsDayCount[]
}
export const pageSmsLogs = (params: {
  pageNum: number
  pageSize: number
  phone?: string
  status?: number
  scene?: number
  startDate?: string
  endDate?: string
}) => http.get<PageResult<SmsLog>>('/sms-logs', params)
export const getSmsStats = () => http.get<SmsStats>('/sms-logs/stats')

// ---- 公告 ----
export interface Notice {
  id: number
  title: string
  content: string | null
  sort: number
  status: number
  /** 显示在哪些端（小程序管理里的 id，逗号分隔）；空 = 全部 */
  appIds: string | null
  createdAt: string
}
export type NoticeSave = Pick<Notice, 'title' | 'content' | 'sort' | 'status'> & { appIds?: number[] }
export const pageNotices = (params: { pageNum: number; pageSize: number }) => http.get<PageResult<Notice>>('/notices', params)
export const createNotice = (data: NoticeSave) => http.post<number>('/notices', data)
export const updateNotice = (id: number, data: NoticeSave) => http.put<void>(`/notices/${id}`, data)
export const deleteNotice = (id: number) => http.delete<void>(`/notices/${id}`)

// ---- 系统参数 ----
export interface SysConfig {
  id: number
  configKey: string
  configValue: string
  remark: string | null
}
export const listConfigs = () => http.get<SysConfig[]>('/configs')
export const updateConfig = (key: string, value: string) => http.put<void>(`/configs/${key}`, { value })
/** 测试 DeepSeek 连接：返回结果说明 */
export const testAi = () => request<string>({ url: '/configs/ai-test', method: 'post', timeout: 60000 })

// ---- 协议文档（用户协议、隐私政策） ----
export interface AppDocument {
  id: number
  docKey: string
  title: string
  content: string
  updatedAt: string
}
export const listDocuments = () => http.get<AppDocument[]>('/documents')
export const updateDocument = (key: string, title: string, content: string) =>
  http.put<void>(`/documents/${key}`, { title, content })

// ---- 反馈 ----
export interface Feedback {
  id: number
  /** 1 题目纠错 2 意见建议 */
  type: number
  questionId?: number
  stemText?: string
  content: string
  /** 0 待处理 1 已处理 */
  status: number
  reply?: string
  user?: string
  createdAt: string
  updatedAt: string
}
export const pageFeedback = (params: { pageNum: number; pageSize: number; type?: number; status?: number }) =>
  http.get<PageResult<Feedback>>('/feedback', params)
export const handleFeedback = (id: number, data: { reply?: string; status: number }) => http.put<void>(`/feedback/${id}`, data)

// ---- Banner ----
export interface Banner {
  id: number
  image: string
  link: string | null
  sort: number
  status: number
  /** 显示在哪些端（小程序管理里的 id，逗号分隔）；空 = 全部 */
  appIds: string | null
  createdAt: string
}
export type BannerSave = Pick<Banner, 'image' | 'link' | 'sort' | 'status'> & { appIds?: number[] }
export const listBanners = () => http.get<Banner[]>('/banners')
export const createBanner = (data: BannerSave) => http.post<number>('/banners', data)
export const updateBanner = (id: number, data: BannerSave) => http.put<void>(`/banners/${id}`, data)
export const deleteBanner = (id: number) => http.delete<void>(`/banners/${id}`)

// ---- 风险告警（防偷题） ----
export interface RiskAlert {
  id: number
  userId: number
  username: string | null
  phone: string | null
  nickname: string | null
  /** 用户状态：1 正常 0 禁用 */
  userStatus: number | null
  alertType: 'hour_questions' | 'day_questions' | 'hour_sessions'
  alertDate: string
  metric: number
  threshold: number
  ip: string | null
  status: number
  handledBy: string | null
  handledAt: string | null
  remark: string | null
  createdAt: string
  updatedAt: string
}
export const pageRiskAlerts = (params: { pageNum: number; pageSize: number; status?: number; alertType?: string }) =>
  http.get<PageResult<RiskAlert>>('/risk-alerts', params)
export const handleRiskAlert = (id: number, remark: string) => http.put<void>(`/risk-alerts/${id}/handle`, { remark })

// ---- 飞书推送 ----
export const sendFeishuTest = () => http.post<void>('/notify/test')
export const sendDailyReport = (date?: string) => http.post<void>(`/notify/daily-report${date ? `?date=${date}` : ''}`)

// ---- 题目笔记（用户的私密笔记） ----
export interface NoteRow {
  id: number
  content: string
  images: string[]
  user: { id: number; username: string | null; phone: string | null; nickname: string | null; avatar: string | null; status: number | null }
  moduleId: number
  moduleName: string | null
  bankId: number
  bankName: string | null
  chapterName: string | null
  questionId: number
  questionType: number | null
  /** 题干纯文本预览 */
  stemText: string | null
  /** false：题目已被删除 */
  questionExists: boolean
  createdAt: string
  updatedAt: string
}
export interface NoteQuery {
  pageNum: number
  pageSize: number
  moduleId?: number
  bankId?: number
  /** 笔记内容 */
  keyword?: string
  /** 用户 ID / 手机号 / 用户名 / 昵称 */
  user?: string
  userId?: number
  questionId?: number
  hasImage?: number
  /** created 添加时间（默认） / updated 修改时间 */
  sort?: string
}
export const pageNotes = (params: NoteQuery) => http.get<PageResult<NoteRow>>('/notes', params)
export const deleteNote = (id: number) => http.delete<void>(`/notes/${id}`)
export const batchDeleteNotes = (ids: number[]) => http.post<void>('/notes/batch-delete', { ids })
