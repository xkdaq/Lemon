import { closeOrder, createOrder, getOrder, mockPay, yuan, type Order, type Plan } from '@/api/pay'
import { clearAccessCache } from './access'
import { getWxCode } from './wxAuth'

/**
 * 小程序虚拟支付（道具直购）：wx.login 拿 code → 后端下单并签名 → wx.requestVirtualPayment → 轮询订单结果。
 * 发货以后端收到微信推送为准；前端 success 后轮询订单（带 sync，后端会向微信查单），几秒内一般就能看到已支付。
 * iPhone 走 Apple 支付（微信 8.0.68+、iOS 15+）；安卓 / Windows 走微信支付。
 */

/** 去购买页（可带模块） */
export function goBuy(moduleId?: number | null) {
  uni.navigateTo({ url: `/pages/buy/index${moduleId ? `?moduleId=${moduleId}` : ''}` })
}

function platform(): string {
  try {
    return (uni.getDeviceInfo?.().platform || uni.getSystemInfoSync().platform || '').toLowerCase()
  } catch {
    return ''
  }
}

export function isIos() {
  return platform() === 'ios'
}

function compareVersion(a: string, b: string) {
  const x = a.split('.').map((n) => parseInt(n, 10) || 0)
  const y = b.split('.').map((n) => parseInt(n, 10) || 0)
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    if ((x[i] ?? 0) !== (y[i] ?? 0)) return (x[i] ?? 0) > (y[i] ?? 0) ? 1 : -1
  }
  return 0
}

/** 当前设备不能购买的原因；能买返回 null */
export function payUnsupportedReason(): string | null {
  // #ifdef MP-WEIXIN
  if (!uni.canIUse('requestVirtualPayment')) return '当前微信版本太低，请升级微信后再购买'
  if (isIos()) {
    try {
      const wxVersion = uni.getAppBaseInfo?.().version ?? uni.getSystemInfoSync().version ?? ''
      if (wxVersion && compareVersion(wxVersion, '8.0.68') < 0) return 'iPhone 购买需要微信 8.0.68 及以上版本，请先升级微信'
      const system = uni.getDeviceInfo?.().system ?? uni.getSystemInfoSync().system ?? ''
      const iosMajor = parseInt(/(\d+)/.exec(system)?.[1] ?? '0', 10)
      if (iosMajor && iosMajor < 15) return 'iPhone 购买需要 iOS 15 及以上版本'
    } catch {
      // 拿不到版本信息时交给微信判断
    }
  }
  return null
  // #endif
  // #ifndef MP-WEIXIN
  return import.meta.env.DEV ? null : '请在微信小程序里购买'
  // #endif
}

type PayResult = 'paid' | 'pending' | 'cancel'

/** 微信支付失败的提示（-2 取消不提示） */
function failText(errCode?: number, errMsg?: string) {
  const map: Record<number, string> = {
    [-1]: '支付失败，请稍后再试',
    [-4]: '支付被风控拦截，请稍后再试或联系客服',
    [-15002]: '订单号重复，请重新下单',
    [-15007]: '登录状态已过期，请重新购买',
    [-15010]: '商品暂未上架，请稍后再试',
    [-15013]: '商品价格有变动，请刷新后再买',
    [-15014]: '商品刚更新，大约 10 分钟后生效，请稍后再试',
    [-15020]: '操作太快了，请稍后再试',
  }
  return (errCode != null && map[errCode]) || `支付失败${errCode != null ? `（${errCode}）` : ''}${errMsg ? `：${errMsg}` : ''}`
}

/** 微信支付失败的错误：message 是给用户看的提示，errCode / errMsg 是微信原样返回的 */
export interface PayError extends Error {
  errCode?: number
  errMsg?: string
  /** 这台设备付不了，要引导用户联系客服开通 */
  needService?: boolean
  /** 付不了的常见原因，让用户自己先对一下 */
  hint?: string
}

/** iPhone 报错误码 4：微信文档里没有，按苹果 StoreKit 的错误码推断是「这台设备不允许付款」（SKErrorPaymentNotAllowed） */
const APPLE_NOT_ALLOWED = 4
const APPLE_NOT_ALLOWED_HINT = [
  '苹果没有允许这次付款，常见原因：',
  '1. App Store 登录的不是中国大陆区的 Apple ID',
  '2. 手机「屏幕使用时间」里关闭了 App 内购买',
  '3. 用的不是官方版微信（如多开、分身）',
].join('\n')

/**
 * 这台设备付不了、只能找客服手动开通的错误，都是 iPhone 上 Apple 支付用不了：
 * -15001 INVALID_PLATFORM（微信版本、系统都够时多半是 Apple ID 不是中国大陆区）、4 苹果不允许付款。
 * 提示里保留原始错误，方便排查。
 */
function toPayError(errCode?: number, errMsg?: string): PayError {
  const notAllowed = errCode === APPLE_NOT_ALLOWED && isIos()
  return Object.assign(new Error(failText(errCode, errMsg)), {
    errCode,
    errMsg,
    needService: notAllowed || !!errMsg?.includes('INVALID_PLATFORM'),
    hint: notAllowed ? APPLE_NOT_ALLOWED_HINT : undefined,
  })
}

function requestPayment(params: { mode: string; signData: string; paySig: string; signature: string }): Promise<'ok' | 'cancel'> {
  return new Promise((resolve, reject) => {
    // #ifdef MP-WEIXIN
    wx.requestVirtualPayment({
      mode: params.mode as 'short_series_goods',
      signData: params.signData,
      paySig: params.paySig,
      signature: params.signature,
      success: () => resolve('ok'),
      fail: (err: { errCode?: number; errMsg?: string }) => {
        if (err.errCode === -2) return resolve('cancel')
        reject(toPayError(err.errCode, err.errMsg))
      },
    })
    // #endif
    // #ifndef MP-WEIXIN
    reject(new Error('请在微信小程序里购买'))
    // #endif
  })
}

/** 轮询订单直到已支付（最多约 12 秒）；返回最后一次查到的订单 */
async function waitPaid(orderNo: string): Promise<Order | null> {
  let last: Order | null = null
  for (let i = 0; i < 8; i++) {
    await new Promise((r) => setTimeout(r, i === 0 ? 800 : 1500))
    last = await getOrder(orderNo, true).catch(() => last)
    if (last && last.status !== 0) return last
  }
  return last
}

function confirmMock(plan: Plan): Promise<boolean> {
  return new Promise((resolve) => {
    uni.showModal({
      title: '开发环境',
      content: `后端是 mock 模式，不会真的扣款。模拟支付 ¥${yuan(plan.price)}？`,
      confirmText: '模拟支付',
      success: (r) => resolve(r.confirm),
      fail: () => resolve(false),
    })
  })
}

/**
 * 购买套餐：成功返回已支付的订单；用户取消返回 'cancel'；已付款但结果还没确认返回 'pending'（订单号在 orderNo）。
 * 失败抛出带提示文字的 Error（微信支付失败时是 PayError）；needService = true 时要引导用户联系客服开通。
 */
export async function purchase(plan: Plan): Promise<{ result: PayResult; order: Order | null; orderNo?: string }> {
  const reason = payUnsupportedReason()
  if (reason) throw new Error(reason)
  let wxCode = await getWxCode()
  // 网页端本地开发：后端 mock 时任意 mock: 开头的 code 都能用
  if (!wxCode && import.meta.env.DEV) wxCode = 'mock:h5-dev'
  if (!wxCode) throw new Error('获取微信登录状态失败，请重试')
  const { orderNo, payParams } = await createOrder({ planId: plan.id, wxCode, platform: platform() || undefined })
  if (payParams.mock) {
    if (!(await confirmMock(plan))) {
      closeOrder(orderNo).catch(() => {})
      return { result: 'cancel', order: null, orderNo }
    }
    await mockPay(orderNo)
  } else {
    // 没付成的单马上关掉，「我的订单」里不留一堆待支付（后端会先向微信确认确实没付款）
    let paid: 'ok' | 'cancel'
    try {
      paid = await requestPayment(payParams)
    } catch (e) {
      const { errCode, errMsg } = e as PayError
      closeOrder(orderNo, errCode ?? -1, errMsg).catch(() => {})
      throw e
    }
    if (paid === 'cancel') {
      closeOrder(orderNo).catch(() => {})
      return { result: 'cancel', order: null, orderNo }
    }
  }
  uni.showLoading({ title: '确认支付结果', mask: true })
  try {
    const order = await waitPaid(orderNo)
    clearAccessCache()
    return { result: order && order.status === 1 ? 'paid' : 'pending', order, orderNo }
  } finally {
    uni.hideLoading()
  }
}
