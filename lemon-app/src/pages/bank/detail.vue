<script setup lang="ts">
import { appName } from '@/utils/features'
import { computed, ref } from 'vue'
import { onLoad, onShareAppMessage, onShow } from '@dcloudio/uni-app'
import { getBankDetail } from '@/api/content'
import { BankType, type Chapter, type Course, type QuestionBank } from '@/api/types'
import { goPractice } from '@/utils/nav'
import ProgressBar from '@/components/ProgressBar.vue'
import ChapterSections from '@/components/ChapterSections.vue'
import AccessBanner from '@/components/AccessBanner.vue'
import EmptyState from '@/components/EmptyState.vue'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 题库详情：
 * - 科目型：显示科目列表（马原、毛中特…），点进去看章节
 * - 试卷型：直接显示试卷列表
 */
const bank = ref<QuestionBank>()
const courses = ref<Course[]>([])
const papers = ref<Chapter[]>([])

let bankId = 0
onLoad((query) => {
  bankId = Number(query?.bankId)
})

onShareAppMessage(() => ({ title: bank.value ? `一起刷「${bank.value.name}」` : appName.value, path: `/pages/bank/detail?bankId=${bankId}` }))

// 从考试页返回时刷新成绩
onShow(async () => {
  // 刷新期间标题栏显示加载，避免把旧进度当成没保存
  uni.showNavigationBarLoading()
  const res = await getBankDetail(bankId).finally(() => uni.hideNavigationBarLoading())
  bank.value = res.bank
  courses.value = res.courses
  papers.value = res.chapters
  // 科目型题库只有一个科目（如“章节1000题”）：直接进章节列表，省一次点击
  if (res.bank.type === BankType.COURSE && res.courses.length === 1) {
    const c = res.courses[0]
    uni.redirectTo({ url: `/pages/chapter/list?bankId=${c.bankId}&courseId=${c.id}&moduleId=${res.bank.moduleId}&name=${encodeURIComponent(res.bank.name)}` })
    return
  }
  uni.setNavigationBarTitle({ title: res.bank.name })
})

/** 回看最近一次考试：成绩页，可继续「查看解析」看每题的作答 */
function openLastExam(p: Chapter) {
  if (p.lastExamId) uni.navigateTo({ url: `/pages/practice/result?sessionId=${p.lastExamId}` })
}

/** 整个题库的总进度（试卷型） */
const sum = (k: 'questionCount' | 'doneCount' | 'correctCount') => papers.value.reduce((n, p) => n + p[k], 0)
const total = computed(() => ({ total: sum('questionCount'), done: sum('doneCount'), correct: sum('correctCount') }))
const accuracy = computed(() => (total.value.done ? Math.round((total.value.correct / total.value.done) * 100) : 0))

function openCourse(c: Course) {
  uni.navigateTo({ url: `/pages/chapter/list?bankId=${c.bankId}&courseId=${c.id}&moduleId=${bank.value?.moduleId ?? ''}&name=${encodeURIComponent(c.name)}` })
}

</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view v-if="bank">
    <AccessBanner :module-id="bank.moduleId" />
    <template v-if="bank.type === BankType.COURSE">
      <view class="section-label">选择科目</view>
      <view v-if="courses.length" class="card list-card">
        <view v-for="c in courses" :key="c.id" class="list-row" @click="openCourse(c)">
          <text class="name course-title">{{ c.name }}</text>
          <view class="ic ic-chevron" />
        </view>
      </view>
      <EmptyState v-else icon="book" title="暂无科目" desc="题库内容正在整理中" />
    </template>

    <template v-else>
      <view v-if="papers.length" class="hero-summary">
        <view class="hero-top">
          <view>
            <view class="hero-label">{{ bank.name }} · {{ papers.length }} 套</view>
            <view class="hero-fig"><text class="hero-num">{{ total.done }}</text><text class="hero-unit">/ {{ total.total }} 题</text></view>
          </view>
          <view class="hero-right">
            <view v-if="total.done" class="hero-acc">正确率 {{ accuracy }}%</view>
            <view class="hero-sub">{{ total.done ? '展开可按题型练习' : '挑一套开始刷' }}</view>
          </view>
        </view>
        <view class="hero-bar">
          <ProgressBar :total="total.total" :done="total.done" :correct="total.correct" :show-text="false" />
        </view>
      </view>
      <view class="section-label">选择试卷</view>
      <view v-for="p in papers" :key="p.id" class="card">
        <view class="paper-head">
          <view class="name">{{ p.name }}</view>
          <text v-if="p.lastScore != null" class="tag last-exam" @click="openLastExam(p)">上次 {{ p.lastScore }} 分 · 查看 ›</text>
        </view>
        <view class="muted">
          {{ p.questionCount }} 题<text v-if="p.timeLimit"> · {{ p.timeLimit }} 分钟</text><text v-if="p.totalScore"> · 满分 {{ p.totalScore }}</text>
        </view>
        <view class="paper-progress">
          <ProgressBar :total="p.questionCount" :done="p.doneCount" :correct="p.correctCount" />
        </view>
        <ChapterSections :chapter="p">
          <template #actions>
            <view class="paper-actions">
              <text class="btn btn-small" @click="goPractice(p.id, 'practice')">{{ p.inProgressModes.includes(1) ? '继续练习' : '逐题练习' }}</text>
              <text class="btn btn-small btn-primary" @click="goPractice(p.id, 'exam')">{{ p.inProgressModes.includes(3) ? '继续考试' : '模拟考试' }}</text>
            </view>
          </template>
        </ChapterSections>
      </view>
      <EmptyState v-if="!papers.length" icon="book" title="暂无试卷" desc="试卷内容正在整理中" />
    </template>
  </view>
</template>

<style lang="scss" scoped>
.hero-summary {
  padding: 24rpx 32rpx 8rpx;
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
.course-title {
  flex: 1;
}
/* 可点：回看最近一次考试 */
.last-exam {
  padding: 6rpx 18rpx;
  font-size: 22rpx;
  font-weight: 500;
  background: $lemon-spark-soft;
  color: $lemon-spark-text;
}
.name {
  font-size: 30rpx;
  font-weight: 600;
  color: $lemon-text;
}
.paper-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16rpx;
}
.paper-progress {
  margin-top: 18rpx;
}
.paper-actions {
  display: flex;
  justify-content: flex-end;
  gap: 14rpx;
}
</style>
