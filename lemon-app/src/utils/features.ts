import { ref } from 'vue'
import brand from '@/brand.json'
import { refreshMpTabBar } from './tabBar'

/**
 * 后台「系统参数」控制的用户端开关和文案，启动时随 /app-config 拉取：
 * - showActivation：激活码入口（输入激活码、「去激活」引导）；网页端始终显示，小程序按后台开关
 * - showRestore：「恢复老系统错题」入口；只有导入过老系统数据的实例才显示，小程序还要看后台开关
 * - showPay：购买入口（虚拟支付只能在小程序里用），小程序按后台开关；网页端只在本地开发时跟随开关（配合后端 mock 联调）
 * - homeSlogan / shareTitle：首页标语、分享标题；后台留空时用品牌配置包（brands/）里的默认值
 * - appName：当前小程序（网页端）在「小程序管理」里填的显示名称（首页标题、海报、购买页），留空用品牌配置包里的名称
 * - reciteEnabled：这个端显不显示「背诵」标签页：有能看的背诵资料，小程序还要后台「小程序管理」里打开了背诵开关
 * 这些都是后端按当前小程序取的：「小程序管理」里单独设置过的用它，没设置的用系统参数。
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
  appName?: string
  recite?: boolean
}
const cached: Cached = uni.getStorageSync(CACHE_KEY) || {}

export const showActivation = ref(!isMp || cached.activation === true)
/** 能购买的端：小程序；网页端开发环境（后端 mock 时可模拟支付） */
const payCapable = isMp || import.meta.env.DEV
export const showPay = ref(payCapable && cached.pay === true)
export const showRestore = ref((isMp ? cached.restore === true : true) && cached.restoreEnabled !== false)
export const homeSlogan = ref(cached.slogan || brand.slogan)
export const shareTitle = ref(cached.shareTitle || brand.shareTitle)
export const appName = ref(cached.appName || brand.name)
export const reciteEnabled = ref(cached.recite !== false)

export interface FeatureConfig {
  mpActivation?: boolean
  mpPay?: boolean
  mpRestore?: boolean
  restoreEnabled?: boolean
  homeSlogan?: string
  shareTitle?: string
  appName?: string
  reciteEnabled?: boolean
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
  appName.value = cfg.appName || brand.name
  reciteEnabled.value = cfg.reciteEnabled !== false
  uni.setStorageSync(CACHE_KEY, {
    activation: showActivation.value,
    pay: showPay.value,
    restore: isMp ? showRestore.value : undefined,
    restoreEnabled,
    slogan: cfg.homeSlogan || '',
    shareTitle: cfg.shareTitle || '',
    appName: cfg.appName || '',
    recite: reciteEnabled.value,
  } satisfies Cached)
  // 小程序的标签栏读上面存的 recite，所以要存完再刷新
  applyReciteTab()
}

/**
 * 隐藏或显示「背诵」标签页（第 2 个）。网页端用 uni-app 自带 tabBar 的接口；
 * 小程序是自定义标签栏，它读本地缓存的 recite（上面 setFeatures 已经存好），这里让当前页的标签栏马上刷新。
 */
export function applyReciteTab() {
  // #ifdef H5
  uni.setTabBarItem({ index: 1, visible: reciteEnabled.value, fail: () => {} })
  // #endif
  // #ifdef MP-WEIXIN
  refreshMpTabBar()
  // #endif
}
