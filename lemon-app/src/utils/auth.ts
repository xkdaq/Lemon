const TOKEN_KEY = 'lemon_token'

export const getToken = (): string => uni.getStorageSync(TOKEN_KEY) || ''
export const setToken = (token: string) => uni.setStorageSync(TOKEN_KEY, token)
export const removeToken = () => uni.removeStorageSync(TOKEN_KEY)
export const isLoggedIn = () => !!getToken()

/** 当前小程序的 AppID（H5 为空）。后端按它区分是哪个小程序：用哪套微信配置、显示哪些模块 */
let appId: string | undefined
export function getAppId(): string {
  if (appId === undefined) {
    appId = ''
    // #ifdef MP-WEIXIN
    try {
      appId = uni.getAccountInfoSync().miniProgram.appId || ''
    } catch {
      appId = ''
    }
    // #endif
  }
  return appId
}

/**
 * 设备信息，后台用户详情的登录记录里显示：p 平台、b 品牌、m 型号、s 系统、w 微信版本，
 * 每个值做 encodeURIComponent，用 ; 连接。取不到的字段不带，后端再从 User-Agent 里补。
 */
let device: string | undefined
export function getDevice(): string {
  if (device === undefined) {
    device = ''
    try {
      // 新接口取不到时退回 getSystemInfoSync（基础库较老 / H5）
      const d = (uni.getDeviceInfo?.() ?? uni.getSystemInfoSync()) as Record<string, unknown>
      const parts: [string, unknown][] = [['p', d.platform], ['b', d.brand], ['m', d.model], ['s', d.system]]
      // #ifdef MP-WEIXIN
      parts.push(['w', (uni.getAppBaseInfo?.() as Record<string, unknown> | undefined)?.version])
      // #endif
      device = parts
        .filter(([, v]) => v != null && String(v).trim() !== '')
        .map(([k, v]) => `${k}=${encodeURIComponent(String(v).trim().slice(0, 64))}`)
        .join(';')
    } catch {
      device = ''
    }
  }
  return device
}

/** 每个请求都带的头：登录 token + 小程序 AppID + 设备信息 */
export function authHeader(): Record<string, string> {
  const h: Record<string, string> = {}
  const token = getToken()
  if (token) h.Authorization = `Bearer ${token}`
  const id = getAppId()
  if (id) h['X-App-Id'] = id
  const dev = getDevice()
  if (dev) h['X-Device'] = dev
  return h
}
