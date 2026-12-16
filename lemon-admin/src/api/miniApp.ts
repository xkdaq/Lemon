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
}

export const listMiniApps = () => http.get<MiniApp[]>('/mini-apps')
export const createMiniApp = (data: MiniAppSave) => http.post<number>('/mini-apps', data)
export const updateMiniApp = (id: number, data: MiniAppSave) => http.put<void>(`/mini-apps/${id}`, data)
export const deleteMiniApp = (id: number) => http.delete<void>(`/mini-apps/${id}`)
