<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { getChapters } from '@/api/content'
import type { Chapter } from '@/api/types'
import { goPractice } from '@/utils/nav'
import ProgressBar from '@/components/ProgressBar.vue'
import ChapterSections from '@/components/ChapterSections.vue'
import AccessBanner from '@/components/AccessBanner.vue'
import EmptyState from '@/components/EmptyState.vue'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

const chapters = ref<Chapter[]>([])
const loaded = ref(false)
let bankId = 0
const moduleId = ref<number>()
let courseId = 0

onLoad((query) => {
  uni.setNavigationBarTitle({ title: decodeURIComponent(query?.name ?? '章节') })
  bankId = Number(query?.bankId)
  moduleId.value = Number(query?.moduleId) || undefined
  courseId = Number(query?.courseId)
})

// 从做题页返回时刷新进度
onShow(async () => {
  chapters.value = await getChapters(bankId, courseId)
  loaded.value = true
})

/** 本科目总进度 */
const sum = (k: 'questionCount' | 'doneCount' | 'correctCount') => chapters.value.reduce((n, c) => n + c[k], 0)
const total = computed(() => ({ total: sum('questionCount'), done: sum('doneCount'), correct: sum('correctCount') }))
const accuracy = computed(() => (total.value.done ? Math.round((total.value.correct / total.value.done) * 100) : 0))
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view>
    <AccessBanner :module-id="moduleId" />
    <view v-if="chapters.length" class="hero-summary">
      <view class="hero-top">
        <view>
          <view class="hero-label">本科目 · {{ chapters.length }} 章</view>
          <view class="hero-fig"><text class="hero-num">{{ total.done }}</text><text class="hero-unit">/ {{ total.total }} 题</text></view>
        </view>
        <view class="hero-right">
          <view v-if="total.done" class="hero-acc">正确率 {{ accuracy }}%</view>
          <view class="hero-sub">{{ total.done ? '展开可按题型练习' : '从第一章开始刷' }}</view>
        </view>
      </view>
      <view class="hero-bar">
        <ProgressBar :total="total.total" :done="total.done" :correct="total.correct" :show-text="false" />
      </view>
    </view>
    <view v-for="c in chapters" :key="c.id" class="card">
      <view class="name">{{ c.name }}</view>
      <view class="progress">
        <ProgressBar :total="c.questionCount" :done="c.doneCount" :correct="c.correctCount" />
      </view>
      <ChapterSections :chapter="c">
        <template #actions>
          <view class="actions">
            <text class="btn btn-small" @click="goPractice(c.id, 'recite')">背题</text>
            <text class="btn btn-small btn-primary" @click="goPractice(c.id, 'practice')">{{ c.inProgressModes.includes(1) ? '继续练习' : '练习' }}</text>
          </view>
        </template>
      </ChapterSections>
    </view>
    <EmptyState v-if="loaded && !chapters.length" icon="book" title="暂无章节" desc="该科目下的章节内容正在整理中" />
  </view>
</template>

<style lang="scss" scoped>
.hero-summary {
  padding: 24rpx 32rpx 12rpx;
}
.hero-top {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16rpx;
}
.hero-fig {
  margin-top: 4rpx;
}
.hero-right {
  text-align: right;
  padding-bottom: 8rpx;
}
.hero-acc {
  font-size: 24rpx;
  font-weight: 500;
  color: $lemon-spark-text;
  font-variant-numeric: tabular-nums;
}
.hero-bar {
  margin-top: 20rpx;
}
.name {
  font-size: 30rpx;
  font-weight: 600;
  color: $lemon-text;
}
.progress {
  margin-top: 18rpx;
}
.actions {
  display: flex;
  gap: 14rpx;
}
</style>
