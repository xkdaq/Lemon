<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { Mode, getResult, getSession, modeLabel, type Result } from '@/api/practice'
import { formatSeconds } from '@/utils/html'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

const result = ref<Result>()
const firstWrongIndex = ref(-1)
/** 按小节练习时的小节，再练一次沿用 */
let section: string | null | undefined

onLoad(async (query) => {
  const id = Number(query?.sessionId)
  const [r, s] = await Promise.all([getResult(id), getSession(id)])
  result.value = r
  section = s.section
  firstWrongIndex.value = r.wrongQuestionIds.length ? s.questionIds.indexOf(r.wrongQuestionIds[0]) : -1
  uni.setNavigationBarTitle({ title: r.mode === Mode.EXAM ? '考试成绩' : `${modeLabel[r.mode].replace('模式', '')}结果` })
})

const isExam = computed(() => result.value?.mode === Mode.EXAM)
/** 正确率按已判题目计算（考试中主观题不判） */
const accuracy = computed(() => {
  const r = result.value
  if (!r) return 0
  const judged = isExam.value ? r.total - r.subjectiveCount : r.answered
  return judged > 0 ? Math.round((r.correct / judged) * 100) : 0
})

function review(index = 0) {
  uni.navigateTo({ url: `/pages/practice/index?sessionId=${result.value!.sessionId}&index=${index}` })
}

/** 错题重练 / 收藏练习没有章节，回到列表重新发起 */
const canRestart = computed(() => !!result.value?.chapterId)

function again() {
  const r = result.value!
  const mode = r.mode === Mode.EXAM ? 'exam' : 'practice'
  const sec = section ? `&section=${encodeURIComponent(section)}` : ''
  uni.redirectTo({ url: `/pages/practice/index?chapterId=${r.chapterId}&mode=${mode}&restart=1${sec}` })
}

function back() {
  uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/index/index' }) })
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view v-if="result" class="result">
    <view class="card summary-card">
      <view class="hero-block">
        <view class="muted">{{ result.chapterName ? `${result.chapterName} · ` : '' }}{{ modeLabel[result.mode] }}</view>
        <view v-if="isExam" class="big">
          <text class="num">{{ result.score ?? 0 }}</text><text class="unit"> / {{ result.totalScore }} 分</text>
        </view>
        <view v-else class="big">
          <text class="num">{{ accuracy }}</text><text class="unit">% 正确率</text>
        </view>
        <view v-if="isExam && result.subjectiveCount" class="muted note">
          含 {{ result.subjectiveCount }} 道主观题未计分，请对照参考答案自查
        </view>
        <view v-else-if="result.wrongQuestionIds.length" class="status-pill">
          <view class="status-dot" />
          <text>本次答错 {{ result.wrongQuestionIds.length }} 题，已收录至错题集</text>
        </view>
        <view v-else-if="result.mode === Mode.WRONG && result.correct" class="status-pill">
          <view class="status-dot" />
          <text>连续答对达标后将自动移出错题集</text>
        </view>
        <view v-else-if="result.mode === Mode.PUNCH" class="status-pill">
          <view class="status-dot" />
          <text>打卡已完成，返回活动页查看日历</text>
        </view>
      </view>

      <view class="stats">
        <view class="stat"><view class="v">{{ result.total }}</view><view class="stat-label">总题数</view></view>
        <view class="stat"><view class="v">{{ result.answered }}</view><view class="stat-label">已作答</view></view>
        <view class="stat"><view class="v right">{{ result.correct }}</view><view class="stat-label">答对</view></view>
        <view class="stat"><view class="v wrong">{{ result.wrongQuestionIds.length }}</view><view class="stat-label">答错</view></view>
        <view class="stat"><view class="v">{{ formatSeconds(result.costSeconds) }}</view><view class="stat-label">用时</view></view>
      </view>
    </view>

    <view class="actions">
      <view v-if="firstWrongIndex >= 0" class="act-main" @click="review(firstWrongIndex)">查看 {{ result.wrongQuestionIds.length }} 道错题</view>
      <view v-else class="act-main" @click="review(0)">查看全部解析</view>
      <view class="act-row">
        <view v-if="firstWrongIndex >= 0" class="act-sub" @click="review(0)">查看全部解析</view>
        <view v-if="canRestart" class="act-sub" @click="again">{{ isExam ? '重新考试' : '再练一次' }}</view>
      </view>
      <view class="act-back" @click="back">返回</view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.result {
  padding-top: 12rpx;
}
.summary-card {
  padding: 0;
  overflow: hidden;
}
.hero-block {
  text-align: center;
  padding: 52rpx 32rpx 44rpx;
}
.big {
  margin-top: 18rpx;
}
.num {
  font-size: 92rpx;
  font-weight: 600;
  line-height: 1;
  letter-spacing: -2rpx;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}
.unit {
  font-size: 28rpx;
  color: $lemon-muted;
}
.note {
  margin-top: 16rpx;
  font-size: 24rpx;
}
.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 10rpx;
  margin-top: 24rpx;
  padding: 8rpx 22rpx;
  border-radius: 999rpx;
  background: $lemon-spark-soft;
  color: $lemon-spark-text;
  font-size: 23rpx;
}
.status-dot {
  width: 11rpx;
  height: 11rpx;
  border-radius: 50%;
  background: $lemon-spark;
}
.stats {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  padding: 28rpx 8rpx;
  border-top: 1px solid $lemon-line;
}
.stat {
  text-align: center;
  border-right: 1px solid $lemon-line;
}
.stat:last-child {
  border-right: none;
}
.v {
  font-size: 30rpx;
  font-weight: 600;
  color: $lemon-text;
  margin-bottom: 6rpx;
  font-variant-numeric: tabular-nums;
}
.stat-label {
  font-size: 21rpx;
  color: $lemon-muted-light;
}
.right {
  color: $lemon-success;
}
.wrong {
  color: $lemon-danger;
}
.actions {
  padding: 12rpx 32rpx 48rpx;
}
.act-main,
.act-sub {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 88rpx;
  border-radius: 999rpx;
  font-size: 29rpx;
  font-weight: 500;
}
.act-main:active,
.act-sub:active {
  opacity: 0.78;
}
.act-main {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.act-row {
  display: flex;
  gap: 20rpx;
  margin-top: 20rpx;
}
.act-row:empty {
  display: none;
}
.act-sub {
  flex: 1;
  background: $lemon-surface;
  color: $lemon-text;
}
.act-back {
  margin-top: 28rpx;
  text-align: center;
  font-size: 27rpx;
  color: $lemon-muted-light;
  padding: 12rpx;
}
</style>
