/**
 * 分销邀请码：从分享卡片（?inviter=xxx）、小程序码（scene = i=xxx）、网页邀请链接（?inviter=xxx）进来时记下，
 * 注册时带给后端绑定邀请人。以最近一次为准，30 天内有效；只对新注册用户有效（老用户不绑定）。
 */
const KEY = 'lemon_inviter'
const TTL = 30 * 24 * 3600 * 1000

interface Saved {
  code: string
  ts: number
}

function valid(code: unknown): code is string {
  return typeof code === 'string' && /^[0-9A-Za-z]{4,16}$/.test(code)
}

/** 从启动参数里取邀请码（onLaunch / onShow 的 options.query） */
export function captureInviter(query?: Record<string, unknown> | null) {
  let code: unknown = query?.inviter
  if (!code && typeof query?.scene === 'string') {
    // 小程序码：scene 是 encodeURIComponent 过的 "i=XXXXXX"
    const scene = decodeURIComponent(query.scene)
    code = /(?:^|&)i=([0-9A-Za-z]+)/.exec(scene)?.[1]
  }
  // #ifdef H5
  if (!code) code = new URLSearchParams(location.search).get('inviter') ?? undefined
  // #endif
  if (valid(code)) {
    uni.setStorageSync(KEY, { code: code.toUpperCase(), ts: Date.now() } satisfies Saved)
  }
}

/** 注册时带上的邀请码；没有或过期返回 undefined */
export function getInviter(): string | undefined {
  const s = uni.getStorageSync(KEY) as Saved | ''
  if (!s || !valid(s.code) || Date.now() - s.ts > TTL) return undefined
  return s.code
}

export function clearInviter() {
  uni.removeStorageSync(KEY)
}
