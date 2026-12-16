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

/** 每个请求都带的头：登录 token + 小程序 AppID */
export function authHeader(): Record<string, string> {
  const h: Record<string, string> = {}
  const token = getToken()
  if (token) h.Authorization = `Bearer ${token}`
  const id = getAppId()
  if (id) h['X-App-Id'] = id
  return h
}
