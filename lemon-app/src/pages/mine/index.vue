<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import * as authApi from '@/api/auth'
import { getStats, type Stats } from '@/api/mine'
import { getDistMe } from '@/api/dist'
import type { AppUser } from '@/api/types'
import { isLoggedIn } from '@/utils/auth'
import { showRestore } from '@/utils/features'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

const user = ref<AppUser | null>(null)
const stats = ref<Stats | null>(null)
/** 后台设成分销用户（且启用）才显示「分销中心」 */
const isDistributor = ref(false)

onShow(async () => {
  if (!isLoggedIn()) {
    user.value = null
    stats.value = null
    isDistributor.value = false
    return
  }
  const [u, s, d] = await Promise.all([authApi.getMe().catch(() => null), getStats().catch(() => null), getDistMe().catch(() => null)])
  user.value = u
  stats.value = s
  isDistributor.value = !!d
})

const goLogin = () => uni.navigateTo({ url: '/pages/login/index' })
const openProfile = () => uni.navigateTo({ url: '/pages/profile/index' })
/** 设置不需要登录（主题、字号是本机设置） */
const openSettings = () => uni.navigateTo({ url: '/pages/settings/index' })
const go = (url: string) => (user.value ? uni.navigateTo({ url }) : goLogin())
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <!-- 顶部个人信息：去外框直铺画布 -->
    <view class="profile" @click="user ? openProfile() : goLogin()">
      <view class="avatar">
        <text v-if="user">{{ user.nickname?.slice(0, 1) || '柠' }}</text>
        <view v-else class="ic ic-user" />
      </view>
      <view class="profile-info">
        <view class="nickname">{{ user?.nickname ?? '点击登录' }}</view>
        <view class="profile-sub">{{ user ? `ID ${user.username}` : '登录后同步做题记录' }}</view>
      </view>
      <view v-if="stats?.streakDays" class="streak-pill">
        <view class="streak-dot" />
        <text>连续 {{ stats.streakDays }} 天</text>
      </view>
      <view class="ic ic-chevron" />
    </view>

    <!-- 四列做题统计 -->
    <view class="card stats">
      <view class="stat">
        <view class="num">{{ stats?.questionTotal ?? '–' }}</view>
        <view class="stat-label">做过题数</view>
      </view>
      <view class="stat">
        <view class="num">{{ stats ? `${stats.accuracy}%` : '–' }}</view>
        <view class="stat-label">正确率</view>
      </view>
      <view class="stat">
        <view class="num">{{ stats?.todayCount ?? '–' }}</view>
        <view class="stat-label">今日作答</view>
      </view>
      <view class="stat">
        <view class="num">{{ stats?.answerTotal ?? '–' }}</view>
        <view class="stat-label">累计作答</view>
      </view>
    </view>

    <!-- 错题集 / 收藏集 -->
    <view class="collections">
      <view class="collection" @click="go('/pages/wrong/index')">
        <view class="collection-head">
          <text class="collection-name">错题集</text>
          <view class="wrong-dot" />
        </view>
        <view class="collection-count">
          <text>{{ stats ? stats.wrongCount : '–' }}</text>
          <text class="unit">题</text>
        </view>
        <view class="collection-tip">答错自动收录，随时重练</view>
      </view>
      <view class="collection" @click="go('/pages/favorite/index')">
        <view class="collection-head">
          <text class="collection-name">收藏集</text>
          <view class="ic ic-bookmark" />
        </view>
        <view class="collection-count">
          <text>{{ stats ? stats.favoriteCount : '–' }}</text>
          <text class="unit">题</text>
        </view>
        <view class="collection-tip">做题时标记的重点题</view>
      </view>
    </view>

    <!-- 学习与账户分组 -->
    <view class="card list-card">
      <view class="list-row" @click="go('/pages/activate/index')">
        <view class="ic ic-modules" />
        <text class="menu-text">我的模块</text>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="go('/pages/note/list')">
        <view class="ic ic-note" />
        <text class="menu-text">我的笔记</text>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="go('/pages/order/list')">
        <view class="ic ic-order" />
        <text class="menu-text">我的订单</text>
        <view class="ic ic-chevron" />
      </view>
      <view v-if="isDistributor" class="list-row" @click="go('/pages/dist/index')">
        <view class="ic ic-share" />
        <text class="menu-text">分销中心</text>
        <view class="ic ic-chevron" />
      </view>
    </view>

    <!-- 系统与工具分组 -->
    <view class="card list-card">
      <view v-if="showRestore" class="list-row" @click="go('/pages/restore/index')">
        <view class="ic ic-restore" />
        <text class="menu-text">恢复老系统错题</text>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="openSettings">
        <view class="ic ic-settings" />
        <text class="menu-text">设置</text>
        <view class="ic ic-chevron" />
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}

/* 个人信息直铺画布 */
.profile {
  display: flex;
  align-items: center;
  gap: 24rpx;
  padding: 24rpx 32rpx 16rpx;
}
.profile:active {
  opacity: 0.78;
}
.avatar {
  width: 100rpx;
  height: 100rpx;
  border-radius: 50%;
  background: $lemon-subtle;
  color: $lemon-text;
  font-size: 36rpx;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.profile-info {
  flex: 1;
  min-width: 0;
}
.nickname {
  font-size: 35rpx;
  font-weight: 600;
  color: $lemon-text;
  line-height: 1.25;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.profile-sub {
  font-size: 24rpx;
  color: $lemon-muted-light;
  margin-top: 8rpx;
  font-variant-numeric: tabular-nums;
}
.streak-pill {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 8rpx;
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  background: $lemon-surface;
  color: $lemon-text;
  font-size: 23rpx;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.streak-dot {
  width: 11rpx;
  height: 11rpx;
  border-radius: 50%;
  background: $lemon-spark;
}

/* 四列统计 */
.stats {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  padding: 28rpx 8rpx;
  margin-top: 16rpx;
  margin-bottom: 20rpx;
}
.stat {
  text-align: center;
  border-right: 1px solid $lemon-line;
  padding: 0 6rpx;
}
.stat:last-child {
  border-right: none;
}
.num {
  font-size: 34rpx;
  font-weight: 600;
  color: $lemon-text;
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
}
.stat-label {
  font-size: 22rpx;
  color: $lemon-muted-light;
  margin-top: 8rpx;
}

/* 错题集 / 收藏集 */
.collections {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20rpx;
  margin: 0 32rpx 20rpx;
}
.collection {
  background: $lemon-surface;
  border-radius: $lemon-radius;
  padding: 30rpx 32rpx;
}
.collection:active {
  opacity: 0.8;
}
.collection-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.collection-name {
  font-size: 27rpx;
  font-weight: 500;
  color: $lemon-text;
}
.wrong-dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 50%;
  background: $lemon-danger;
}
.collection-count {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
  margin-top: 18rpx;
  font-size: 52rpx;
  font-weight: 600;
  line-height: 1.1;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}
.unit {
  font-size: 24rpx;
  font-weight: 400;
  color: $lemon-muted-light;
}
.collection-tip {
  font-size: 23rpx;
  color: $lemon-muted-light;
  margin-top: 12rpx;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 菜单列表 */
.menu-text {
  flex: 1;
  font-size: 29rpx;
  color: $lemon-text;
}
</style>
