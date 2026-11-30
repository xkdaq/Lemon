import { ref } from 'vue'
import brand from '@/brand.json'

/**
 * 后台「系统参数」控制的用户端开关和文案，启动时随 /app-config 拉取：
 * - showActivation：激活码入口（输入激活码、「去激活」引导）；网页端始终显示，小程序按后台开关
 * - showRestore：「恢复老系统错题」入口；只有导入过老系统数据的实例才显示，小程序还要看后台开关
 * - showPay：购买入口（虚拟支付只能在小程序里用），小程序按后台开关；网页端只在本地开发时跟随开关（配合后端 mock 联调）
 * - homeSlogan / shareTitle：首页标语、分享标题；后台留空时用品牌配置包（brands/）里的默认值
 * 拿到后台配置前按上次缓存；小程序没有缓存时默认隐藏开关类入口（审核期间宁可少显示）。
 */
const CACHE_KEY = 'lemon_mp_features'

let isMp = false
// #ifdef MP-WEIXIN
isMp = true
// #endif

interface Cached {
  activation?: boolean
  pay?: boolean
  restore?: boolean
  restoreEnabled?: boolean
  slogan?: string
  shareTitle?: string
}
const cached: Cached = uni.getStorageSync(CACHE_KEY) || {}

export const showActivation = ref(!isMp || cached.activation === true)
/** 能购买的端：小程序；网页端开发环境（后端 mock 时可模拟支付） */
const payCapable = isMp || import.meta.env.DEV
export const showPay = ref(payCapable && cached.pay === true)
export const showRestore = ref((isMp ? cached.restore === true : true) && cached.restoreEnabled !== false)
export const homeSlogan = ref(cached.slogan || brand.slogan)
export const shareTitle = ref(cached.shareTitle || brand.shareTitle)

export interface FeatureConfig {
  mpActivation?: boolean
  mpPay?: boolean
  mpRestore?: boolean
  restoreEnabled?: boolean
  homeSlogan?: string
  shareTitle?: string
}

/** 用后台最新配置更新开关和文案 */
export function setFeatures(cfg: FeatureConfig) {
  const restoreEnabled = cfg.restoreEnabled !== false
  if (isMp) {
    showActivation.value = !!cfg.mpActivation
    showRestore.value = !!cfg.mpRestore && restoreEnabled
  } else {
    showRestore.value = restoreEnabled
  }
  showPay.value = payCapable && !!cfg.mpPay
  homeSlogan.value = cfg.homeSlogan || brand.slogan
  shareTitle.value = cfg.shareTitle || brand.shareTitle
  uni.setStorageSync(CACHE_KEY, {
    activation: showActivation.value,
    pay: showPay.value,
    restore: isMp ? showRestore.value : undefined,
    restoreEnabled,
    slogan: cfg.homeSlogan || '',
    shareTitle: cfg.shareTitle || '',
  } satisfies Cached)
}
