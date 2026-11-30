import { getToken, removeToken } from './auth'
import { silentLogin } from './wxAuth'
import { showActivation, showPay } from './features'

/** 接口错误，code 为后端业务码（401 未登录等），网络错误为 -1 */
export class ApiError extends Error {
  constructor(public code: number, message: string) {
    super(message)
  }
}

/** 后端统一响应体 */
interface R<T> {
  code: number
  msg: string
  data: T
}

const BASE = import.meta.env.VITE_API_BASE

/** 后端业务码：模块未激活（data = { moduleId, moduleName }） */
export const NEED_ACTIVATION = 1010

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE'

export interface RequestOptions {
  /** 出错时不弹提示、不跳转（静默登录等后台请求用） */
  quiet?: boolean
  /** 内部用：401 后已经静默登录重试过一次 */
  retried?: boolean
}

/** 多个请求同时 401 时只打开一次登录页 */
let lastLoginNav = 0
function goLogin() {
  const now = Date.now()
  if (now - lastLoginNav < 1500) return
  const pages = getCurrentPages()
  if (pages[pages.length - 1]?.route === 'pages/login/index') return
  lastLoginNav = now
  uni.navigateTo({ url: '/pages/login/index' })
}

/**
 * GET 参数去掉 undefined / null：小程序会把它们拼成字符串 "undefined" / "null"
 * （如 `moduleId=undefined`），后端按数字解析时报参数错误。
 */
function cleanParams(data?: object): object | undefined {
  if (!data) return data
  return Object.fromEntries(Object.entries(data).filter(([, v]) => v !== undefined && v !== null))
}

/**
 * uni.request 封装：H5 / 小程序通用。
 * code=401 时清 token：小程序先静默登录（微信绑过账号）再重发一次，不行再跳登录页；
 * 其它非 0 code 弹 toast 并 reject。
 */
export function request<T>(method: Method, url: string, data?: object, opts: RequestOptions = {}): Promise<T> {
  return new Promise((resolve, reject) => {
    const token = getToken()
    uni.request({
      url: BASE + url,
      method,
      data: (method === 'GET' ? cleanParams(data) : data) as UniApp.RequestOptions['data'],
      header: token ? { Authorization: `Bearer ${token}` } : {},
      success: (res) => {
        if (res.statusCode === 429) {
          if (opts.quiet) return reject(new ApiError(429, '操作太频繁'))
          uni.showToast({ title: '操作太频繁，请稍后再试', icon: 'none' })
          reject(new ApiError(429, '操作太频繁'))
          return
        }
        const body = res.data as R<T>
        if (body?.code === 0) {
          resolve(body.data)
          return
        }
        if (opts.quiet) {
          reject(new ApiError(body?.code ?? -1, body?.msg ?? '请求失败'))
          return
        }
        if (body?.code === 401) {
          removeToken()
          if (!opts.retried) {
            silentLogin().then((ok) => {
              if (ok) {
                request<T>(method, url, data, { ...opts, retried: true }).then(resolve, reject)
              } else {
                goLogin()
                reject(new ApiError(401, body.msg ?? '请先登录'))
              }
            })
            return
          }
          goLogin()
        } else if (body?.code === NEED_ACTIVATION) {
          // 模块未激活：引导去激活（没登录先登录）
          const moduleId = (body.data as { moduleId?: number } | null)?.moduleId
          if (showPay.value && getToken()) {
            // 小程序能买：模块有在售套餐就引导去购买，否则按下面的激活码 / 只提示处理
            needActivationBuy(body.msg, moduleId)
            reject(new ApiError(body.code, body.msg))
            return
          }
          if (!showActivation.value) {
            // 小程序隐藏了激活码入口：只提示，不引导去激活
            uni.showModal({ title: '暂未开通', content: body.msg, showCancel: false, confirmText: '知道了' })
            reject(new ApiError(body.code, body.msg))
            return
          }
          uni.showModal({
            title: '需要激活',
            content: `${body.msg}。可以在「我的 → 我的模块」里输入激活码。`,
            confirmText: '去激活',
            success: (r) => {
              if (!r.confirm) return
              uni.navigateTo({ url: getToken() ? `/pages/activate/index${moduleId ? `?moduleId=${moduleId}` : ''}` : '/pages/login/index' })
            },
          })
        } else {
          uni.showToast({ title: body?.msg || '请求失败', icon: 'none' })
        }
        reject(new ApiError(body?.code ?? -1, body?.msg ?? '请求失败'))
      },
      fail: (err) => {
        if (opts.quiet) return reject(new ApiError(-1, err.errMsg ?? '网络异常'))
        uni.showToast({ title: '网络异常，请稍后再试', icon: 'none' })
        reject(new ApiError(-1, err.errMsg ?? '网络异常'))
      },
    })
  })
}

export const http = {
  get: <T>(url: string, params?: object) => request<T>('GET', url, params),
  post: <T>(url: string, data?: object) => request<T>('POST', url, data),
  put: <T>(url: string, data?: object) => request<T>('PUT', url, data),
  delete: <T>(url: string) => request<T>('DELETE', url),
}

/** 「需要激活」时能买的模块引导去购买页；不能买的退回激活码 / 只提示 */
function needActivationBuy(msg: string, moduleId?: number) {
  request<{ modules: { moduleId: number; buyable: boolean }[] }>('GET', '/access', undefined, { quiet: true })
    .then((a) => a.modules.find((m) => m.moduleId === moduleId)?.buyable === true)
    .catch(() => false)
    .then((buyable) => {
      if (buyable) {
        uni.showModal({
          title: '需要开通',
          content: `${msg.replace('需要激活后才能使用', '需要开通后才能使用')}。开通后可以刷该模块下的全部题目。`,
          confirmText: '去开通',
          success: (r) => {
            if (r.confirm) uni.navigateTo({ url: `/pages/buy/index${moduleId ? `?moduleId=${moduleId}` : ''}` })
          },
        })
      } else if (showActivation.value) {
        uni.showModal({
          title: '需要激活',
          content: `${msg}。可以在「我的 → 我的模块」里输入激活码。`,
          confirmText: '去激活',
          success: (r) => {
            if (r.confirm) uni.navigateTo({ url: `/pages/activate/index${moduleId ? `?moduleId=${moduleId}` : ''}` })
          },
        })
      } else {
        uni.showModal({ title: '暂未开通', content: msg, showCancel: false, confirmText: '知道了' })
      }
    })
}
