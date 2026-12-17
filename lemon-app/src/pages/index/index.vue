<script setup lang="ts">
import { getCurrentInstance, nextTick, onUnmounted, ref, watch } from 'vue'
import { onPullDownRefresh, onShareAppMessage, onShareTimeline, onShow } from '@dcloudio/uni-app'
import { getHome } from '@/api/content'
import type { Banner, ExamModule, LastSession, Notice } from '@/api/types'
import { assetUrl } from '@/utils/html'
import { modeLabel } from '@/api/practice'
import { getStats, type Stats } from '@/api/mine'
import { isLoggedIn } from '@/utils/auth'
import { listCamps, type CampCard } from '@/api/punch'
import { LOGIN_EVENT } from '@/utils/wxAuth'
import { usePageTheme } from '@/utils/settings'
import { appName, homeSlogan, shareTitle } from '@/utils/features'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

const modules = ref<ExamModule[]>([])
const notices = ref<Notice[]>([])
const lastSession = ref<LastSession | null>(null)
const banners = ref<Banner[]>([])
/** 进行中的打卡活动（首页最多显示 3 个） */
const camps = ref<CampCard[]>([])
const HOME_CAMPS = 3
/** 登录后首页顶部显示今日作答次数 */
const stats = ref<Stats | null>(null)
/** 网站必须在首页底部展示 ICP 备案号（仅 H5） */
const icpNo = import.meta.env.VITE_ICP_NO

async function load() {
  const [res, s, c] = await Promise.all([
    getHome(),
    isLoggedIn() ? getStats().catch(() => null) : Promise.resolve(null),
    listCamps().catch(() => [] as CampCard[]),
  ])
  stats.value = s
  camps.value = c.filter((x) => x.endDate >= today())
  modules.value = res.modules
  notices.value = res.notices
  nextTick(measureNotice)
  lastSession.value = res.lastSession
  banners.value = res.banners
}

// 每次回到首页刷新“继续上次练习”
onShow(() => {
  load()
  setTitle()
})
// 首页标题用这个小程序在后台填的显示名称（pages.json 里是品牌默认名；启动时配置可能晚到，到了再改一次）
function setTitle() {
  uni.setNavigationBarTitle({ title: appName.value, fail: () => {} })
}
watch(appName, setTitle)
// 小程序启动时静默登录可能比首页加载晚，登录完成后再刷新一次
uni.$on(LOGIN_EVENT, load)
onUnmounted(() => uni.$off(LOGIN_EVENT, load))

// 小程序分享（转发给朋友 / 朋友圈）
onShareAppMessage(() => ({ title: shareTitle.value, path: '/pages/index/index' }))
onShareTimeline(() => ({ title: shareTitle.value }))
onPullDownRefresh(async () => {
  await load().finally(() => uni.stopPullDownRefresh())
})

/** 公告：所有公告标题连成一行，放不下就从右往左循环滚动 */
const instance = getCurrentInstance()
const noticeScroll = ref(false)
const noticeDuration = ref(10)
const NOTICE_SPEED = 50 // 每秒滚动的像素
function measureNotice() {
  noticeScroll.value = false
  if (!notices.value.length) return
  nextTick(() => {
    uni.createSelectorQuery().in(instance?.proxy)
      .select('.notice-box').boundingClientRect()
      .select('.notice-item').boundingClientRect()
      .exec(([box, item]) => {
        if (!box || !item || item.width <= box.width) return
        noticeDuration.value = Math.max(6, Math.round(item.width / NOTICE_SPEED))
        noticeScroll.value = true
      })
  })
}
const noticeText = () => notices.value.map((n) => n.title).join('　　')

function openNotice() {
  const n = notices.value[0]
  if (notices.value.length === 1 && !n.content) return
  uni.showModal({
    title: notices.value.length === 1 ? '公告' : `公告（${notices.value.length}）`,
    content: notices.value.map((x) => (x.content ? `${x.title}\n${x.content}` : x.title)).join('\n\n'),
    showCancel: false,
    confirmText: '知道了',
  })
}

/** Banner 跳转：站内页面直接打开；外链只有 H5 能打开 */
function openBanner(b: Banner) {
  if (!b.link) return
  if (b.link.startsWith('/pages/')) {
    uni.navigateTo({ url: b.link, fail: () => uni.switchTab({ url: b.link! }) })
    return
  }
  // #ifdef H5
  window.open(b.link, '_blank', 'noopener')
  // #endif
  // #ifndef H5
  uni.setClipboardData({ data: b.link })
  // #endif
}

function openIcp() {
  // #ifdef H5
  window.open('https://beian.miit.gov.cn/', '_blank', 'noopener')
  // #endif
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

function continueLast() {
  uni.navigateTo({ url: `/pages/practice/index?sessionId=${lastSession.value!.sessionId}` })
}

function today() {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function openAllCamps() {
  uni.navigateTo({ url: '/pages/punch/list' })
}

function openCamp(c: CampCard) {
  uni.navigateTo({ url: `/pages/punch/detail?id=${c.id}` })
}

function openModule(m: ExamModule) {
  uni.navigateTo({ url: `/pages/bank/list?moduleId=${m.id}&name=${encodeURIComponent(m.name)}` })
}

function continuePercent(s: LastSession) {
  if (!s.total) return 0
  return Math.min(100, Math.round(((s.currentIndex + 1) / s.total) * 100))
}

function remainCount(s: LastSession) {
  return Math.max(0, s.total - (s.currentIndex + 1))
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <!-- 顶部学习节奏区：无外框直铺画布 -->
    <view v-if="stats" class="hero-row">
      <view class="hero-left">
        <view class="hero-label">今日作答</view>
        <view class="hero-fig">
          <text class="hero-num">{{ stats.todayCount }}</text>
          <text class="hero-unit">次</text>
        </view>
      </view>
      <view class="hero-right">
        <view v-if="stats.streakDays" class="streak-inline">
          <view class="spark-dot" />
          <text class="streak-text">连续 {{ stats.streakDays }} 天</text>
        </view>
        <view class="hero-sub">已做 {{ stats.questionTotal }} 题 · 正确率 {{ stats.accuracy }}%</view>
      </view>
    </view>
    <view v-else class="hero-guest">
      <view class="guest-slogan">{{ homeSlogan }}</view>
      <view class="brand-row">
        <text class="brand">{{ appName }}</text>
        <view class="brand-dot" />
      </view>
      <view class="guest-foot">
        <text class="guest-tip">每天刷一点，登录后同步进度</text>
        <view class="guest-login" @click="goLogin">
          <text>去登录</text>
          <view class="ic ic-chevron" />
        </view>
      </view>
    </view>

    <!-- 可选运营 Banner -->
    <swiper v-if="banners.length" class="banner" circular autoplay :indicator-dots="banners.length > 1" indicator-active-color="#fff">
      <swiper-item v-for="b in banners" :key="b.id" @click="openBanner(b)">
        <image class="banner-img" :src="assetUrl(b.image)" mode="aspectFill" />
      </swiper-item>
    </swiper>

    <!-- 细公告条 -->
    <view v-if="notices.length" class="notice" @click="openNotice">
      <view class="ic ic-bell" />
      <text class="notice-label">公告</text>
      <view class="notice-box">
        <view class="notice-track" :class="{ scrolling: noticeScroll }" :style="{ animationDuration: `${noticeDuration}s` }">
          <text class="notice-item">{{ noticeText() }}</text>
          <text v-if="noticeScroll" class="notice-item">{{ noticeText() }}</text>
        </view>
      </view>
      <view class="ic ic-chevron" />
    </view>

    <!-- 继续上次练习：单卡直达 + 底部青柠细进度条 -->
    <view v-if="lastSession" class="card continue" @click="continueLast">
      <view class="continue-body">
        <view class="continue-top">
          <text class="continue-bank">上次{{ modeLabel[lastSession.mode].replace('模式', '') }} · {{ lastSession.bankName }}</text>
          <text class="continue-count">{{ lastSession.currentIndex + 1 }} / {{ lastSession.total }}</text>
        </view>
        <view class="continue-main">
          <view class="continue-info">
            <view class="continue-title">{{ lastSession.chapterName }}</view>
            <view class="continue-meta">
              {{ modeLabel[lastSession.mode] }}<text v-if="remainCount(lastSession) > 0"> · 剩余 {{ remainCount(lastSession) }} 题</text>
            </view>
          </view>
          <view class="continue-pill">继续</view>
        </view>
      </view>
      <view class="continue-rail">
        <view class="continue-fill" :style="{ width: `${continuePercent(lastSession)}%` }" />
      </view>
    </view>

    <!-- 选择科目 -->
    <view class="section-label">选择科目</view>
    <view class="card list-card">
      <view v-for="m in modules" :key="m.id" class="list-row" @click="openModule(m)">
        <view class="module-badge">{{ m.name.slice(0, 1) }}</view>
        <view class="module-name">{{ m.name }}</view>
        <view class="ic ic-chevron" />
      </view>
    </view>

    <!-- 每日打卡 -->
    <template v-if="camps.length">
      <view class="section-label punch-label">
        <text>每日打卡</text>
        <view v-if="camps.length > HOME_CAMPS" class="more" @click="openAllCamps">
          <text>全部</text>
          <view class="ic ic-chevron" />
        </view>
      </view>
      <view class="card list-card">
        <view v-for="c in camps.slice(0, HOME_CAMPS)" :key="c.id" class="list-row" @click="openCamp(c)">
          <view class="camp-main">
            <view class="camp-name">{{ c.name }}</view>
            <view class="camp-meta">每天 {{ c.questionCount }} 题 · {{ c.memberCount }} 人参加</view>
          </view>
          <view v-if="c.todayDone" class="pill-done">
            <view class="ic ic-check" />
            <text>已打卡</text>
          </view>
          <view v-else-if="c.joined" class="pill-todo">去打卡</view>
          <view v-else class="ic ic-chevron" />
        </view>
      </view>
    </template>

    <!-- #ifdef H5 -->
    <view v-if="icpNo" class="icp" @click="openIcp">{{ icpNo }}</view>
    <!-- #endif -->
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}

/* 顶部已登录节奏区 */
.hero-row {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  padding: 24rpx 32rpx 12rpx;
}
.hero-fig {
  display: flex;
  align-items: baseline;
  margin-top: 4rpx;
}
.hero-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8rpx;
  padding-bottom: 8rpx;
}
.streak-inline {
  display: inline-flex;
  align-items: center;
  gap: 10rpx;
}
.spark-dot {
  width: 12rpx;
  height: 12rpx;
  border-radius: 50%;
  background: $lemon-spark;
}
.streak-text {
  font-size: 24rpx;
  font-weight: 500;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}

/* 顶部未登录区 */
.hero-guest {
  padding: 28rpx 32rpx 12rpx;
}
.guest-slogan {
  font-size: 24rpx;
  color: $lemon-muted-light;
}
.brand-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin-top: 6rpx;
}
.brand {
  font-size: 50rpx;
  font-weight: 600;
  line-height: 1.25;
  letter-spacing: -1rpx;
  color: $lemon-text;
}
.brand-dot {
  width: 16rpx;
  height: 16rpx;
  border-radius: 50%;
  background: $lemon-spark;
  margin-top: 4rpx;
}
.guest-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12rpx;
}
.guest-tip {
  font-size: 25rpx;
  color: $lemon-muted;
}
.guest-login {
  display: inline-flex;
  align-items: center;
  gap: 4rpx;
  font-size: 25rpx;
  font-weight: 500;
  color: $lemon-text;
}
.guest-login:active {
  opacity: 0.7;
}

/* Banner */
.banner {
  margin: 24rpx 32rpx 0;
  height: 280rpx;
  border-radius: $lemon-radius;
  overflow: hidden;
}
.banner-img {
  width: 100%;
  height: 100%;
}

/* 公告条 */
.notice {
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin: 24rpx 32rpx 0;
  padding: 20rpx 24rpx;
  background: $lemon-surface;
  border-radius: 22rpx;
  font-size: 25rpx;
  color: $lemon-muted;
}
.notice:active {
  opacity: 0.78;
}
.notice-label {
  font-weight: 500;
  color: $lemon-text;
  flex-shrink: 0;
}
.notice-box {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}
.notice-track {
  display: flex;
  width: max-content;
  white-space: nowrap;
}
.notice-item {
  flex-shrink: 0;
}
.notice-track.scrolling .notice-item {
  padding-right: 96rpx;
}
.notice-track.scrolling {
  animation: notice-marquee linear infinite;
}
@keyframes notice-marquee {
  from {
    transform: translateX(0);
  }
  to {
    transform: translateX(-50%);
  }
}

/* 继续上次练习 */
.continue {
  padding: 0;
  margin-top: 24rpx;
  margin-bottom: 8rpx;
  overflow: hidden;
}
.continue:active {
  opacity: 0.85;
}
.continue-body {
  padding: 30rpx 32rpx 28rpx;
}
.continue-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  font-size: 24rpx;
  color: $lemon-muted-light;
}
.continue-bank {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.continue-count {
  flex-shrink: 0;
  color: $lemon-muted;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.continue-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24rpx;
  margin-top: 20rpx;
}
.continue-info {
  flex: 1;
  min-width: 0;
}
.continue-title {
  font-size: 31rpx;
  font-weight: 600;
  color: $lemon-text;
  line-height: 1.35;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.continue-meta {
  font-size: 24rpx;
  color: $lemon-muted-light;
  margin-top: 6rpx;
}
.continue-pill {
  flex-shrink: 0;
  padding: 12rpx 32rpx;
  border-radius: 999rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  font-size: 25rpx;
  font-weight: 500;
  line-height: 1.4;
}
.continue-rail {
  height: 6rpx;
  background: $lemon-subtle;
}
.continue-fill {
  height: 100%;
  background: $lemon-spark;
}

/* 选择科目 */
.module-badge {
  width: 68rpx;
  height: 68rpx;
  border-radius: 18rpx;
  background: $lemon-subtle;
  color: $lemon-text;
  font-size: 28rpx;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.module-name {
  flex: 1;
  min-width: 0;
  font-size: 30rpx;
  font-weight: 500;
  color: $lemon-text;
}

/* 每日打卡 */
.punch-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.more {
  display: inline-flex;
  align-items: center;
  gap: 2rpx;
  font-size: 24rpx;
  font-weight: 400;
  color: $lemon-muted;
}
.camp-main {
  flex: 1;
  min-width: 0;
}
.camp-name {
  font-size: 29rpx;
  font-weight: 500;
  color: $lemon-text;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.camp-meta {
  font-size: 24rpx;
  color: $lemon-muted-light;
  margin-top: 4rpx;
  font-variant-numeric: tabular-nums;
}
.pill-done {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 6rpx;
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  background: $lemon-spark-soft;
  color: $lemon-spark-text;
  font-size: 23rpx;
  font-weight: 500;
  line-height: 1.4;
}
.pill-todo {
  flex-shrink: 0;
  padding: 8rpx 22rpx;
  border-radius: 999rpx;
  border: 1px solid $lemon-line;
  color: $lemon-text;
  font-size: 23rpx;
  font-weight: 500;
  line-height: 1.4;
}

.icp {
  text-align: center;
  font-size: 22rpx;
  color: $lemon-muted-light;
  padding: 48rpx 0 24rpx;
}
</style>
