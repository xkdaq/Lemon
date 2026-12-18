/**
 * 小程序底部标签栏用的是自定义组件（src/custom-tab-bar，原生写法）：微信原生 tabBar 不能单独隐藏某一项，
 * 「背诵」要能按小程序在后台关掉（「小程序管理 → 背诵标签页」）。
 *
 * - 颜色：utils/theme.ts 的 applyTabBar 按当前配色和深浅色写进本地存储 TAB_STYLE_KEY
 * - 显不显示「背诵」：读 utils/features.ts 缓存的 lemon_mp_features.recite
 * 组件每次随页面显示时自己读一遍；这里在设置变化时让当前页的标签栏马上刷新。网页端还是 uni-app 自带的 tabBar。
 */
export const TAB_STYLE_KEY = 'lemon_tabbar'

export interface TabStyle {
  color: string
  selectedColor: string
  bg: string
  border: string
  dark: boolean
}

interface TabBarHost {
  getTabBar?: () => { refresh?: () => void } | null
  $scope?: TabBarHost
}

export function refreshMpTabBar() {
  // #ifdef MP-WEIXIN
  try {
    const page = getCurrentPages().slice(-1)[0] as unknown as TabBarHost | undefined
    const bar = page?.getTabBar?.() ?? page?.$scope?.getTabBar?.()
    bar?.refresh?.()
  } catch {
    // 不是标签页、页面还没渲染好：组件下次显示时会自己刷新
  }
  // #endif
}
