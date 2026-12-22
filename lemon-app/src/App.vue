<script setup lang="ts">
import { onLaunch, onShow } from '@dcloudio/uni-app'
import { applyTheme, watchSystemTheme } from '@/utils/settings'
import { syncAppTheme } from '@/utils/theme'
import { silentLogin } from '@/utils/wxAuth'
import { captureInviter } from '@/utils/inviter'

onLaunch((options) => {
  // 分销邀请码（分享卡片 / 小程序码 / 邀请链接），注册时带上
  captureInviter(options?.query as Record<string, unknown> | undefined)
  // #ifdef H5
  // 微信内置浏览器自带标题栏：隐藏页面自己的标题栏（见样式 html.in-wechat），并固定字号不随微信字体设置放大
  if (/MicroMessenger/i.test(navigator.userAgent)) {
    document.documentElement.classList.add('in-wechat')
    const lock = () => (window as unknown as { WeixinJSBridge?: { invoke: (...a: unknown[]) => void } })
      .WeixinJSBridge?.invoke('setFontSizeCallback', { fontSize: 0 })
    lock()
    document.addEventListener('WeixinJSBridgeReady', lock, false)
  }
  // #endif
  // 先用本地缓存的配色，再拉取后台最新设定
  applyTheme()
  watchSystemTheme()
  syncAppTheme(applyTheme)
  // 小程序：微信绑过账号的直接登录（H5 下什么都不做）
  silentLogin()
})

// 底部 Tab 在启动时可能还没渲染，回到前台时再设置一次颜色
onShow((options) => {
  applyTheme()
  // 小程序在后台时点了别人的分享卡片 / 扫了码，也要记下邀请码
  captureInviter(options?.query as Record<string, unknown> | undefined)
})
</script>

<style lang="scss">
/* 主题色：素白墨青（浅灰白画布 + 纯白卡片 + 深墨主操作 + 克制青柠点缀），深色模式跟随系统 */
@mixin light-vars {
  --bg: #f5f6f5;
  --surface: #ffffff;
  --subtle: #eff1ee;
  --text: #181a18;
  --muted: #7c827c;
  --muted-light: #969b96;
  --line: #eaece9;
  --accent: #181a18;
  --accent-soft: #eff1ee;
  --btn-bg: #181a18;
  --btn-fg: #ffffff;
  --spark: #b6cc26;
  --spark-text: #4e6b18;
  --spark-soft: #f1f5e3;
  --key: #4e6b18;
  --g0: #c5523b;
  --g1: #b7791f;
  --g2: #2f855a;
  /* 进度条“已刷”段：柔和青柠灰 */
  --done-color: #d6dec4;
  /* 答对 / 答错的浅底色 */
  --g2-soft: #e6f2ea;
  --g0-soft: #fbeae7;
  --shadow: none;
}

@mixin dark-vars {
  --bg: #111211;
  --surface: #1a1c1a;
  --subtle: #242624;
  --text: #eceeeb;
  --muted: #989d98;
  --muted-light: #646964;
  --line: #272a27;
  --accent: #739129;
  --accent-soft: #252b17;
  --btn-bg: #eceeeb;
  --btn-fg: #141614;
  --spark: #c5db3a;
  --spark-text: #c5db3a;
  --spark-soft: #252b17;
  --key: #c5db3a;
  --g0: #e0745e;
  --g1: #e0b04d;
  --g2: #5fbf8a;
  --done-color: #3a4622;
  --g2-soft: #1d3126;
  --g0-soft: #36221e;
  --shadow: none;
}

page {
  @include light-vars;

  background: var(--bg);
  color: var(--text);
  font-size: 30rpx;
  line-height: 1.7;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', sans-serif;
  -webkit-font-smoothing: antialiased;
  -webkit-tap-highlight-color: transparent;
  /* 不随系统 / 微信的字体设置自动放大文字（否则文字变大、留白不变，比例失调） */
  -webkit-text-size-adjust: 100%;
  text-size-adjust: 100%;
}

@media (prefers-color-scheme: dark) {
  page {
    @include dark-vars;
  }
}

/* #ifdef H5 */
/* 微信里已有原生标题栏：隐藏页面自带的标题栏，页面整体上移 */
html.in-wechat {
  --window-top: 0px !important;
}
html.in-wechat uni-page-head {
  display: none !important;
}
html,
body {
  -webkit-text-size-adjust: 100% !important;
  text-size-adjust: 100% !important;
}

/* 设置里手动选了主题：覆盖跟随系统（body 和每页的 uni-page-body 上都有变量） */
body.theme-light,
body.theme-light uni-page-body {
  @include light-vars;
  background: var(--bg);
}
body.theme-dark,
body.theme-dark uni-page-body {
  @include dark-vars;
  background: var(--bg);
}
body.theme-light .uni-page-head {
  background-color: #f5f6f5 !important;
  color: #181a18 !important;
}
body.theme-dark .uni-page-head {
  background-color: #111211 !important;
  color: #eceeeb !important;
}
body.theme-light .uni-page-head .uni-btn-icon {
  color: #181a18 !important;
}
body.theme-dark .uni-page-head .uni-btn-icon {
  color: #eceeeb !important;
}
/* 返回键是 SVG，填充色按系统主题写死在 path 上，单改 color 不够 */
body.theme-light .uni-page-head svg path {
  fill: #181a18 !important;
}
body.theme-dark .uni-page-head svg path {
  fill: #eceeeb !important;
}
body.theme-light .uni-tabbar {
  background-color: #ffffff !important;
}
body.theme-dark .uni-tabbar {
  background-color: #161816 !important;
}
body.theme-light .uni-tabbar-border {
  background-color: #eaece9 !important;
}
body.theme-dark .uni-tabbar-border {
  background-color: #272a27 !important;
}
/* #endif */

/*
 * 排版规范（750rpx 设计宽度，手机上 1rpx ≈ 0.5px）
 * - 页面左右留白 32rpx：卡片外边缘、页面大数字区、卡片外小标题都从这里开始
 * - 卡片内边距 28rpx，卡片之间 20rpx
 * - 字号：正文 30 / 列表标题 30 / 次要 26 / 辅助 24 / 小标签 22
 */
/* 卡片：极净白底，依靠底色层级自然区分，去厚重边框与阴影 */
.card {
  background: var(--surface);
  border-radius: $lemon-radius;
  box-shadow: var(--shadow);
  padding: 28rpx 32rpx;
  margin: 20rpx 32rpx;
}

.muted {
  color: var(--muted);
  font-size: 26rpx;
}

/* 卡片外的小标题，如“选择科目” */
.section-label {
  padding: 28rpx 34rpx 12rpx;
  color: var(--muted-light);
  font-size: 24rpx;
  font-weight: 500;
}

/* 大数字头部：如“今日作答” */
.hero {
  padding: 24rpx 32rpx 8rpx;
}
.hero-label {
  color: var(--muted);
  font-size: 24rpx;
}
.hero-num {
  font-size: 76rpx;
  font-weight: 600;
  line-height: 1.1;
  letter-spacing: -2rpx;
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.hero-unit {
  font-size: 26rpx;
  margin-left: 8rpx;
  color: var(--muted);
  font-weight: 400;
}
.hero-sub {
  color: var(--muted-light);
  font-size: 24rpx;
}

/* 去掉微信小程序 / uni-app 原生 <button> 默认自带的 0.5px 矩形伪元素描边（否则大圆角按钮会出现上下断线黑边） */
button::after {
  border: none;
}

/* 输入框占位文字（全局定义，确保小程序 placeholder-class="ph" 能正常命中并随深浅色切换） */
.ph {
  color: var(--muted-light);
}

/* 按钮：默认描边，primary 深墨实心，ghost 浅灰底 */
.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 12rpx;
  border: 1px solid var(--line);
  background: var(--surface);
  color: var(--text);
  padding: 16rpx 32rpx;
  border-radius: 999rpx;
  font-size: 28rpx;
  font-weight: 500;
  line-height: 1.4;
}
.btn:active {
  opacity: 0.78;
  transform: scale(0.985);
}
.btn-primary {
  background: var(--btn-bg);
  border-color: var(--btn-bg);
  color: var(--btn-fg);
}
.btn-ghost {
  background: var(--subtle);
  border-color: transparent;
  color: var(--text);
}
.btn-small {
  padding: 8rpx 24rpx;
  font-size: 26rpx;
}
.btn-block {
  display: flex;
  width: 100%;
  box-sizing: border-box;
  padding: 22rpx 32rpx;
  font-size: 30rpx;
}

.tag {
  display: inline-flex;
  align-items: center;
  gap: 6rpx;
  font-size: 22rpx;
  padding: 4rpx 18rpx;
  border-radius: 999rpx;
  background: var(--subtle);
  color: var(--text);
  white-space: nowrap;
  line-height: 1.5;
}

/* 列表卡片：行与行之间极细分隔线 */
.list-card {
  padding: 0 32rpx;
}
.list-row {
  display: flex;
  align-items: center;
  gap: 22rpx;
  padding: 28rpx 0;
  border-bottom: 1px solid var(--line);
}
.list-row:active {
  opacity: 0.72;
}
.list-row:last-child {
  border-bottom: none;
}
.row-arrow {
  width: 28rpx;
  height: 28rpx;
  flex-shrink: 0;
  display: inline-block;
  color: var(--muted-light);
  font-size: 32rpx;
  line-height: 28rpx;
  text-align: center;
}

/* 极简细线图标（CSS mask 实现，兼容小程序与 H5，自动随深浅色切换） */
.ic {
  display: inline-block;
  flex-shrink: 0;
  background-color: var(--muted);
  -webkit-mask-repeat: no-repeat;
  mask-repeat: no-repeat;
  -webkit-mask-position: center;
  mask-position: center;
  -webkit-mask-size: contain;
  mask-size: contain;
}
.ic-chevron {
  width: 26rpx;
  height: 26rpx;
  background-color: var(--muted-light);
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.9' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M9 18l6-6-6-6'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.9' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M9 18l6-6-6-6'/%3E%3C/svg%3E");
}
.ic-bell {
  width: 28rpx;
  height: 28rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9'/%3E%3Cpath d='M13.73 21a2 2 0 0 1-3.46 0'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9'/%3E%3Cpath d='M13.73 21a2 2 0 0 1-3.46 0'/%3E%3C/svg%3E");
}
.ic-check {
  width: 22rpx;
  height: 22rpx;
  background-color: var(--spark-text);
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='2.4' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M20 6L9 17l-5-5'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='2.4' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M20 6L9 17l-5-5'/%3E%3C/svg%3E");
}
.ic-bookmark {
  width: 30rpx;
  height: 30rpx;
  background-color: var(--spark-text);
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z'/%3E%3C/svg%3E");
}
.ic-wrong {
  width: 30rpx;
  height: 30rpx;
  background-color: var(--spark-text);
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='12' r='9'/%3E%3Cpath d='M15 9l-6 6M9 9l6 6'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.75' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='12' r='9'/%3E%3Cpath d='M15 9l-6 6M9 9l6 6'/%3E%3C/svg%3E");
}
.ic-user {
  width: 40rpx;
  height: 40rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='8' r='4'/%3E%3Cpath d='M4 20c0-3.5 3.6-6 8-6s8 2.5 8 6'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='8' r='4'/%3E%3Cpath d='M4 20c0-3.5 3.6-6 8-6s8 2.5 8 6'/%3E%3C/svg%3E");
}
.ic-modules {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3' y='3' width='7' height='7' rx='1.5'/%3E%3Crect x='14' y='3' width='7' height='7' rx='1.5'/%3E%3Crect x='3' y='14' width='7' height='7' rx='1.5'/%3E%3Crect x='14' y='14' width='7' height='7' rx='1.5'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3' y='3' width='7' height='7' rx='1.5'/%3E%3Crect x='14' y='3' width='7' height='7' rx='1.5'/%3E%3Crect x='3' y='14' width='7' height='7' rx='1.5'/%3E%3Crect x='14' y='14' width='7' height='7' rx='1.5'/%3E%3C/svg%3E");
}
.ic-note {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z'/%3E%3Cpath d='M14 2v6h6M8 13h8M8 17h5'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z'/%3E%3Cpath d='M14 2v6h6M8 13h8M8 17h5'/%3E%3C/svg%3E");
}
.ic-order {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M6 2L3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4z'/%3E%3Cpath d='M3 6h18'/%3E%3Cpath d='M16 10a4 4 0 0 1-8 0'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M6 2L3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4z'/%3E%3Cpath d='M3 6h18'/%3E%3Cpath d='M16 10a4 4 0 0 1-8 0'/%3E%3C/svg%3E");
}
.ic-share {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='18' cy='5' r='3'/%3E%3Ccircle cx='6' cy='12' r='3'/%3E%3Ccircle cx='18' cy='19' r='3'/%3E%3Cpath d='M8.59 13.51l6.83 3.98M15.41 6.51l-6.82 3.98'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='18' cy='5' r='3'/%3E%3Ccircle cx='6' cy='12' r='3'/%3E%3Ccircle cx='18' cy='19' r='3'/%3E%3Cpath d='M8.59 13.51l6.83 3.98M15.41 6.51l-6.82 3.98'/%3E%3C/svg%3E");
}
.ic-restore {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M3 12a9 9 0 1 0 3-6.7L3 8'/%3E%3Cpath d='M3 3v5h5'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M3 12a9 9 0 1 0 3-6.7L3 8'/%3E%3Cpath d='M3 3v5h5'/%3E%3C/svg%3E");
}
.ic-settings {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='12' r='3'/%3E%3Cpath d='M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='12' r='3'/%3E%3Cpath d='M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z'/%3E%3C/svg%3E");
}
.ic-star {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9L12 2.5z'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9L12 2.5z'/%3E%3C/svg%3E");
}
.ic-star-fill {
  width: 34rpx;
  height: 34rpx;
  background-color: var(--spark-text);
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='%23000'%3E%3Cpath d='M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9L12 2.5z'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='%23000'%3E%3Cpath d='M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9L12 2.5z'/%3E%3C/svg%3E");
}
.ic-edit {
  width: 32rpx;
  height: 32rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 20h9'/%3E%3Cpath d='M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 20h9'/%3E%3Cpath d='M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z'/%3E%3C/svg%3E");
}
.ic-grid {
  width: 32rpx;
  height: 32rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3' y='3' width='7' height='7' rx='1.2'/%3E%3Crect x='14' y='3' width='7' height='7' rx='1.2'/%3E%3Crect x='3' y='14' width='7' height='7' rx='1.2'/%3E%3Crect x='14' y='14' width='7' height='7' rx='1.2'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3' y='3' width='7' height='7' rx='1.2'/%3E%3Crect x='14' y='3' width='7' height='7' rx='1.2'/%3E%3Crect x='3' y='14' width='7' height='7' rx='1.2'/%3E%3Crect x='14' y='14' width='7' height='7' rx='1.2'/%3E%3C/svg%3E");
}
/* 草稿纸：一张纸上一笔涂画 */
.ic-draft {
  width: 32rpx;
  height: 32rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3.5' y='3' width='17' height='18' rx='2.2'/%3E%3Cpath d='M7.5 13.5c1.2-2.6 2.4-3.9 3.4-3.9 1.6 0 .2 4.6 1.9 4.6 1.2 0 1.8-2.4 3.7-3.2'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Crect x='3.5' y='3' width='17' height='18' rx='2.2'/%3E%3Cpath d='M7.5 13.5c1.2-2.6 2.4-3.9 3.4-3.9 1.6 0 .2 4.6 1.9 4.6 1.2 0 1.8-2.4 3.7-3.2'/%3E%3C/svg%3E");
}
.ic-close {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.8' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M18 6L6 18M6 6l12 12'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.8' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M18 6L6 18M6 6l12 12'/%3E%3C/svg%3E");
}
.ic-undo {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M9 14L4 9l5-5'/%3E%3Cpath d='M4 9h10.5a5.5 5.5 0 0 1 0 11H11'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M9 14L4 9l5-5'/%3E%3Cpath d='M4 9h10.5a5.5 5.5 0 0 1 0 11H11'/%3E%3C/svg%3E");
}
.ic-redo {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M15 14l5-5-5-5'/%3E%3Cpath d='M20 9H9.5a5.5 5.5 0 0 0 0 11H13'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M15 14l5-5-5-5'/%3E%3Cpath d='M20 9H9.5a5.5 5.5 0 0 0 0 11H13'/%3E%3C/svg%3E");
}
.ic-trash {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M3 6h18'/%3E%3Cpath d='M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6'/%3E%3Cpath d='M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.7' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M3 6h18'/%3E%3Cpath d='M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6'/%3E%3Cpath d='M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2'/%3E%3C/svg%3E");
}
.ic-eye {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M2 12s3.5-6.5 10-6.5S22 12 22 12s-3.5 6.5-10 6.5S2 12 2 12z'/%3E%3Ccircle cx='12' cy='12' r='3'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M2 12s3.5-6.5 10-6.5S22 12 22 12s-3.5 6.5-10 6.5S2 12 2 12z'/%3E%3Ccircle cx='12' cy='12' r='3'/%3E%3C/svg%3E");
}
.ic-eye-off {
  width: 34rpx;
  height: 34rpx;
  -webkit-mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M17.94 17.94A10.6 10.6 0 0 1 12 19.5c-6.5 0-10-7.5-10-7.5a18.5 18.5 0 0 1 4.28-5.12'/%3E%3Cpath d='M9.9 4.8A9.8 9.8 0 0 1 12 4.5c6.5 0 10 7.5 10 7.5a18.5 18.5 0 0 1-2.55 3.63'/%3E%3Cpath d='M14.12 14.12a3 3 0 0 1-4.24-4.24'/%3E%3Cpath d='M3 3l18 18'/%3E%3C/svg%3E");
  mask-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23000' stroke-width='1.65' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M17.94 17.94A10.6 10.6 0 0 1 12 19.5c-6.5 0-10-7.5-10-7.5a18.5 18.5 0 0 1 4.28-5.12'/%3E%3Cpath d='M9.9 4.8A9.8 9.8 0 0 1 12 4.5c6.5 0 10 7.5 10 7.5a18.5 18.5 0 0 1-2.55 3.63'/%3E%3Cpath d='M14.12 14.12a3 3 0 0 1-4.24-4.24'/%3E%3Cpath d='M3 3l18 18'/%3E%3C/svg%3E");
}

/* #ifdef H5 */
/* 系统弹窗（uni.showModal）换成主题样式：纸色卡片 + 圆角按钮 */
uni-modal .uni-mask {
  background: rgba(23, 20, 18, 0.45) !important;
  backdrop-filter: blur(2px);
}
uni-modal .uni-modal {
  width: 82% !important;
  max-width: 320px !important;
  background: var(--surface) !important;
  border: 1px solid var(--line);
  border-radius: 16px !important;
  box-shadow: 0 12px 40px rgba(60, 40, 20, 0.18);
  overflow: hidden;
}
uni-modal .uni-modal__hd {
  padding: 24px 20px 4px !important;
}
uni-modal .uni-modal__title {
  color: var(--text) !important;
  font-size: 18px !important;
  font-weight: 600 !important;
}
uni-modal .uni-modal__bd {
  padding: 8px 24px 4px !important;
  min-height: 0 !important;
  color: var(--muted) !important;
  font-size: 15px !important;
  line-height: 1.6 !important;
}
uni-modal .uni-modal__ft {
  display: flex !important;
  gap: 10px;
  padding: 20px !important;
  line-height: normal !important;
  font-size: 16px !important;
}
uni-modal .uni-modal__ft::after,
uni-modal .uni-modal__btn::after {
  display: none !important;
}
uni-modal .uni-modal__btn {
  flex: 1;
  height: 44px;
  line-height: 44px !important;
  border-radius: 10px;
  font-weight: 500;
}
uni-modal .uni-modal__btn_default {
  background: var(--bg);
  border: 1px solid var(--line);
  color: var(--text) !important;
}
uni-modal .uni-modal__btn_primary {
  background: var(--btn-bg);
  color: var(--btn-fg) !important;
}
uni-modal .uni-modal__btn:active {
  opacity: 0.85;
}
/* 可输入的弹窗（如修改昵称） */
uni-modal .uni-modal__textarea {
  display: block;
  width: calc(100% - 40px) !important;
  margin: 8px 20px 0 !important;
  box-sizing: border-box;
  background: var(--bg) !important;
  color: var(--text) !important;
  border: 1px solid var(--line) !important;
  border-radius: 10px;
  padding: 10px 12px !important;
  font-size: 16px !important;
}
/* #endif */

.empty {
  text-align: center;
  padding: 120rpx 0;
  color: var(--muted);
}
</style>
