<script setup lang="ts">
import { ref } from 'vue'
import { isLoggedIn } from '@/utils/auth'
import { openDocument, type DocKey } from '@/api/site'
import {
  FONT_SCALES, getAutoNext, getFontScale, getLongPressExclude, getTheme,
  setAutoNext, setFontScale, setLongPressExclude, setTheme, type ThemeMode,
} from '@/utils/settings'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 设置：外观（主题：跟随系统 / 浅色 / 深色）、做题（字号、答对自动下一题、多选题长按排除选项）、数据（清除做题记录）、关于（意见反馈、联系客服、用户协议、隐私政策）。
 * 账号相关（昵称、密码）在「我的 → 个人信息」。
 */
const THEMES: { value: ThemeMode; label: string }[] = [
  { value: 'system', label: '跟随系统' },
  { value: 'light', label: '浅色' },
  { value: 'dark', label: '深色' },
]

const theme = ref<ThemeMode>(getTheme())
const fontScale = ref(getFontScale())
const autoNext = ref(getAutoNext())
const longPressExclude = ref(getLongPressExclude())

function pickTheme(v: ThemeMode) {
  theme.value = v
  setTheme(v)
}

function pickFont(v: number) {
  fontScale.value = v
  setFontScale(v)
}

function toggleAutoNext() {
  autoNext.value = !autoNext.value
  setAutoNext(autoNext.value)
}

function toggleLongPressExclude() {
  longPressExclude.value = !longPressExclude.value
  setLongPressExclude(longPressExclude.value)
}

function openDoc(key: DocKey) {
  openDocument(key)
}

/** 联系客服不需要登录 */
function openService() {
  uni.navigateTo({ url: '/pages/service/index' })
}

function openFeedback() {
  uni.navigateTo({ url: isLoggedIn() ? '/pages/feedback/index' : '/pages/login/index' })
}

function openRecords() {
  uni.navigateTo({ url: isLoggedIn() ? '/pages/settings/records' : '/pages/login/index' })
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <view class="section-label">外观</view>
    <view class="card list-card">
      <view class="list-row">
        <view class="grow label">主题</view>
        <view class="segs">
          <text v-for="t in THEMES" :key="t.value" class="seg" :class="{ on: theme === t.value }" @click="pickTheme(t.value)">
            {{ t.label }}
          </text>
        </view>
      </view>
    </view>

    <view class="section-label">做题</view>
    <view class="card list-card">
      <view class="list-row">
        <view class="grow label">字号</view>
        <view class="segs">
          <text v-for="f in FONT_SCALES" :key="f.value" class="seg" :class="{ on: fontScale === f.value }" @click="pickFont(f.value)">
            {{ f.label }}
          </text>
        </view>
      </view>
      <view class="list-row" @click="toggleAutoNext">
        <view class="grow label">答对自动下一题</view>
        <view class="switch" :class="{ on: autoNext }"><view class="knob" /></view>
      </view>
      <view class="list-row" @click="toggleLongPressExclude">
        <view class="grow">
          <view class="label">多选题长按排除选项</view>
          <view class="sub">练习时长按选项变灰，再长按恢复</view>
        </view>
        <view class="switch" :class="{ on: longPressExclude }"><view class="knob" /></view>
      </view>
    </view>

    <view class="section-label">数据</view>
    <view class="card list-card">
      <view class="list-row" @click="openRecords">
        <view class="grow label">清除做题记录</view>
        <view class="ic ic-chevron" />
      </view>
    </view>

    <view class="section-label">关于</view>
    <view class="card list-card">
      <view class="list-row" @click="openFeedback">
        <view class="grow label">意见反馈</view>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="openService">
        <view class="grow label">联系客服</view>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="openDoc('agreement')">
        <view class="grow label">用户协议</view>
        <view class="ic ic-chevron" />
      </view>
      <view class="list-row" @click="openDoc('privacy')">
        <view class="grow label">隐私政策</view>
        <view class="ic ic-chevron" />
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}
.grow {
  flex: 1;
  min-width: 0;
}
.label {
  font-size: 30rpx;
}
.sub {
  margin-top: 4rpx;
  font-size: 23rpx;
  color: $lemon-muted-light;
}

/* 紧凑分段选择器：放在行右侧 */
.segs {
  flex-shrink: 0;
  display: flex;
  padding: 4rpx;
  border-radius: 999rpx;
  background: $lemon-subtle;
}
.seg {
  padding: 10rpx 22rpx;
  border-radius: 999rpx;
  font-size: 24rpx;
  font-weight: 500;
  color: $lemon-muted;
  white-space: nowrap;
}
.seg.on {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}

/* 开关：深墨轨道 + 青柠圆点 */
.switch {
  flex-shrink: 0;
  position: relative;
  width: 84rpx;
  height: 48rpx;
  border-radius: 999rpx;
  background: $lemon-subtle;
  transition: background 0.2s;
}
.switch.on {
  background: $lemon-btn-bg;
}
.knob {
  position: absolute;
  top: 4rpx;
  left: 4rpx;
  width: 40rpx;
  height: 40rpx;
  border-radius: 50%;
  background: $lemon-surface;
  transition: transform 0.2s, background 0.2s;
}
.switch.on .knob {
  transform: translateX(36rpx);
  background: $lemon-spark;
}

</style>
