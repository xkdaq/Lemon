<script setup lang="ts">
import { computed } from 'vue'

/**
 * 三色进度条：
 * - 底色：总题数
 * - 浅色：已刷题数
 * - 深色：答对题数（叠在已刷之上，深色占浅色的比例就是正确率）
 */
const props = withDefaults(defineProps<{ total: number; done: number; correct: number; small?: boolean; showText?: boolean }>(), {
  small: false,
  showText: true,
})

const pct = (n: number) => (props.total > 0 ? Math.min(100, (Math.min(n, props.total) / props.total) * 100) : 0)
const donePct = computed(() => pct(props.done))
const correctPct = computed(() => pct(props.correct))
const accuracy = computed(() => (props.done > 0 ? Math.round((props.correct / props.done) * 100) : 0))
</script>

<template>
  <view class="progress" :class="{ small }">
    <view class="track">
      <view class="done" :style="{ width: `${donePct}%` }" />
      <view class="correct" :style="{ width: `${correctPct}%` }" />
    </view>
    <view v-if="showText" class="text">
      <text>共 {{ total }} 题</text>
      <text class="sep">·</text>
      <text>已刷 {{ Math.min(done, total) }}</text>
      <text class="sep">·</text>
      <text class="acc">正确率 {{ done ? `${accuracy}%` : '--' }}</text>
    </view>
  </view>
</template>

<style lang="scss" scoped>
$track: $lemon-subtle;
$done: var(--done-color);
$correct: $lemon-spark;

.track {
  position: relative;
  height: 10rpx;
  border-radius: 999rpx;
  background: $track;
  overflow: hidden;
}
.small .track {
  height: 8rpx;
}
.done,
.correct {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 999rpx;
  transition: width 0.3s;
}
.done {
  background: $done;
}
.correct {
  background: $correct;
}
.text {
  display: flex;
  align-items: center;
  gap: 10rpx;
  margin-top: 12rpx;
  font-size: 22rpx;
  color: $lemon-muted-light;
  font-variant-numeric: tabular-nums;
}
.small .text {
  font-size: 21rpx;
  gap: 8rpx;
  margin-top: 8rpx;
}
.sep {
  opacity: 0.6;
}
.acc {
  color: $lemon-muted;
}
</style>
