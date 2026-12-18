import { ref } from 'vue'
import { http } from '@/utils/request'

/** 小程序 / 网页端。密钥字段只返回后 4 位（如 ****a1b2），未设置为空串 */
export interface MiniApp {
  id: number
  name: string
  /** 1 微信小程序 2 网页端 */
  type: number
  appid: string | null
  secret: string
  xpayOfferId: string | null
  xpayAppKey: string
  xpaySandboxAppKey: string
  /** 0 现网 1 沙箱 */
  xpayEnv: number
  msgToken: string | null
  msgAesKey: string
  allModules: boolean
  moduleIds: number[]
  /** 消息推送 URL 的路径（前面加接口域名）；网页端为空 */
  msgPath: string | null
  /** 默认小程序：老的消息推送地址和没记 AppID 的老订单按它处理 */
  isDefault: boolean
  bindCount: number
  sort: number
  /** 用户端显示的名称；以下文案、主题、客服为 null 表示用系统参数（品牌默认） */
  brandName: string | null
  slogan: string | null
  shareTitle: string | null
  theme: string | null
  serviceWechat: string | null
  serviceNote: string | null
  /** 小程序显示购买入口 / 激活码入口 / 恢复老系统错题入口（网页端不用） */
  mpPay: boolean
  mpActivation: boolean
  mpRestore: boolean
  /** 小程序显示 AI 解析（还要填了 Key、题库开了才显示） */
  mpAi: boolean
  /** 小程序底部显示「背诵」标签页（还要这个端有能看的背诵资料） */
  mpRecite: boolean
}

/** 保存：密钥字段留空表示不改 */
export interface MiniAppSave {
  name: string
  appid?: string
  secret?: string
  xpayOfferId?: string
  xpayAppKey?: string
  xpaySandboxAppKey?: string
  xpayEnv?: number
  msgToken?: string
  msgAesKey?: string
  allModules: boolean
  moduleIds: number[]
  sort?: number
  brandName?: string
  slogan?: string
  shareTitle?: string
  theme?: string
  serviceWechat?: string
  serviceNote?: string
  mpPay?: boolean
  mpActivation?: boolean
  mpRestore?: boolean
  mpAi?: boolean
  mpRecite?: boolean
}

/** 「显示在」：端 id 列表转成名称；空 = 全部 */
export function appNames(ids: number[], apps: MiniApp[]) {
  if (!ids.length) return '全部'
  return ids.map((id) => apps.find((a) => a.id === id)?.name ?? `#${id}`).join('、')
}

/** 后端存的逗号分隔 id 转成数组 */
export const parseAppIds = (s: string | null | undefined) =>
  (s ?? '').split(',').map((v) => Number(v)).filter((v) => Number.isInteger(v) && v > 0)

export const listMiniApps = () => http.get<MiniApp[]>('/mini-apps')
export const createMiniApp = (data: MiniAppSave) => http.post<number>('/mini-apps', data)
export const updateMiniApp = (id: number, data: MiniAppSave) => http.put<void>(`/mini-apps/${id}`, data)
export const deleteMiniApp = (id: number) => http.delete<void>(`/mini-apps/${id}`)

/** 公告、轮播图等「显示在」下拉框用：小程序和网页端列表，页面间共用一份，打开页面时刷新 */
const shared = ref<MiniApp[]>([])
export function useMiniApps() {
  listMiniApps()
    .then((list) => (shared.value = list))
    .catch(() => {})
  return shared
}
