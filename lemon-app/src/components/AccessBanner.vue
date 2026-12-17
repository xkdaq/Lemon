<script setup lang="ts">
import { ref, watch } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import type { ModuleAccess } from '@/api/access'
import { goActivate, loadAccess } from '@/utils/access'
import { showActivation, showPay } from '@/utils/features'
import { goBuy } from '@/utils/pay'

/** 模块没激活时的提示条：可以试做每章前几题，引导去购买（小程序能买时）或激活 */
const props = defineProps<{ moduleId?: number }>()
const info = ref<ModuleAccess | null>(null)
const trial = ref(0)

async function refresh() {
  if (!props.moduleId) return
  const a = await loadAccess().catch(() => null)
  info.value = a?.modules.find((m) => m.moduleId === props.moduleId) ?? null
  trial.value = a?.trialQuestions ?? 0
}

watch(() => props.moduleId, refresh, { immediate: true })
onShow(refresh)
</script>

<template>
  <view v-if="info && !info.active && showPay && info.buyable" class="access-banner" @click="goBuy(info.moduleId)">
    <view class="accent-bar" />
    <view class="body">
      <view class="text">
        <view class="title">「{{ info.name }}」未开通</view>
        <view class="sub">{{ trial > 0 ? `每章可免费试做前 ${trial} 题，开通后解锁全部` : '开通后才能刷题' }}</view>
      </view>
      <text class="cta">去开通</text>
    </view>
  </view>
  <view v-else-if="info && !info.active && showActivation" class="access-banner" @click="goActivate(info.moduleId)">
    <view class="accent-bar" />
    <view class="body">
      <view class="text">
        <view class="title">「{{ info.name }}」未激活</view>
        <view class="sub">{{ trial > 0 ? `每章可免费试做前 ${trial} 题，激活后解锁全部` : '激活后才能刷题' }}</view>
      </view>
      <text class="cta">去激活</text>
    </view>
  </view>
  <!-- 小程序隐藏激活码入口时：只说明可以试做，不引导激活 -->
  <view v-else-if="info && !info.active" class="access-banner">
    <view class="accent-bar" />
    <view class="body">
      <view class="text">
        <view class="title">「{{ info.name }}」暂未开通</view>
        <view class="sub">{{ trial > 0 ? `每章可免费试做前 ${trial} 题` : '暂时只能浏览题库目录' }}</view>
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.access-banner {
  display: flex;
  align-items: stretch;
  margin: 20rpx 32rpx 0;
  border-radius: $lemon-radius;
  background: $lemon-surface;
  overflow: hidden;
}
.access-banner:active {
  opacity: 0.85;
}
.accent-bar {
  width: 8rpx;
  flex-shrink: 0;
  background: $lemon-spark;
}
.body {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 20rpx;
  padding: 24rpx 28rpx;
}
.text {
  flex: 1;
  min-width: 0;
}
.title {
  font-size: 27rpx;
  font-weight: 600;
  color: $lemon-text;
}
.sub {
  margin-top: 4rpx;
  font-size: 23rpx;
  color: $lemon-muted-light;
}
.cta {
  flex-shrink: 0;
  padding: 10rpx 26rpx;
  border-radius: 999rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  font-size: 24rpx;
  font-weight: 500;
  line-height: 1.4;
}
</style>
