<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { openAi, pollAi } from '@/api/ai'
import { ApiError } from '@/utils/request'

/**
 * AI 解析底部弹框：打开时请求本题的 AI 解析。
 * 已有缓存直接显示；还没生成过时后台开始生成，这里每秒取一次最新内容，边生成边显示。
 * 题干和答案只在顶部简单提示一下（弹框会盖住题目）。
 */
const props = defineProps<{
  sessionId: number
  /** 要看的题；null 时关闭 */
  questionId: number | null
  /** 顶部提示用：题干纯文本、正确答案 */
  stemText?: string
  answerText?: string
}>()
const emit = defineEmits<{ close: [] }>()

/** 生成中轮询间隔、最长等待 */
const POLL_MS = 1000
const MAX_WAIT_MS = 150_000

const visible = computed(() => props.questionId != null)
const status = ref<'loading' | 'generating' | 'done' | 'failed'>('loading')
const content = ref('')
const error = ref('')
const scrollTop = ref(0)
let timer: ReturnType<typeof setTimeout> | undefined
/** 每次打开递增，旧请求回来时丢弃 */
let seq = 0
let startedAt = 0

watch(
  () => props.questionId,
  (id) => {
    stop()
    if (id != null) load(id)
  },
  { immediate: true },
)
onUnmounted(stop)

function stop() {
  seq++
  clearTimeout(timer)
}

async function load(questionId: number) {
  const my = ++seq
  status.value = 'loading'
  content.value = ''
  error.value = ''
  startedAt = Date.now()
  try {
    apply(await openAi(props.sessionId, questionId), my, questionId)
  } catch (e) {
    if (my !== seq) return
    status.value = 'failed'
    error.value = e instanceof ApiError ? e.message : '网络异常，请稍后再试'
  }
}

function apply(r: Awaited<ReturnType<typeof openAi>>, my: number, questionId: number) {
  if (my !== seq) return
  if (r.status === 'done') {
    status.value = 'done'
    content.value = r.content ?? ''
  } else if (r.status === 'generating') {
    status.value = 'generating'
    if (r.content && r.content.length > content.value.length) {
      content.value = r.content
      scrollTop.value += 2000
    }
    if (Date.now() - startedAt > MAX_WAIT_MS) {
      status.value = 'failed'
      error.value = 'AI 生成超时，请稍后重试'
      return
    }
    timer = setTimeout(() => poll(my, questionId), POLL_MS)
  } else {
    status.value = 'failed'
    error.value = r.error || 'AI 解析生成失败，请稍后重试'
  }
}

async function poll(my: number, questionId: number) {
  if (my !== seq) return
  try {
    apply(await pollAi(props.sessionId, questionId), my, questionId)
  } catch {
    // 网络抖动：继续等
    if (my === seq) timer = setTimeout(() => poll(my, questionId), POLL_MS * 2)
  }
}

function retry() {
  if (props.questionId != null) load(props.questionId)
}

function close() {
  stop()
  emit('close')
}

function copy() {
  if (!content.value) return
  const head = props.answerText ? `正确答案：${props.answerText}\n` : ''
  uni.setClipboardData({ data: `${head}${content.value}`, success: () => uni.showToast({ title: '已复制', icon: 'none' }) })
}
</script>

<template>
  <view v-if="visible" class="sheet-mask" @click="close" @touchmove.stop>
    <view class="sheet" @click.stop>
      <view class="sheet-head">
        <text class="sheet-title">AI 解析</text>
        <text class="close" @click="close">✕</text>
      </view>
      <view v-if="stemText" class="q-brief">
        <text class="q-stem">{{ stemText }}</text>
        <text v-if="answerText" class="q-answer">正确答案：{{ answerText }}</text>
      </view>
      <scroll-view scroll-y class="body" :scroll-top="scrollTop" :scroll-with-animation="false">
        <view v-if="status === 'loading' || (status === 'generating' && !content)" class="thinking">
          <view class="dots"><view class="dot" /><view class="dot" /><view class="dot" /></view>
          <text class="muted">AI 正在分析这道题…</text>
        </view>
        <view v-else-if="status === 'failed'" class="failed">
          <text class="muted">{{ error }}</text>
          <button class="retry" @click="retry">重试</button>
        </view>
        <view v-else class="ai-text">
          <text user-select>{{ content }}</text>
          <text v-if="status === 'generating'" class="cursor">▍</text>
        </view>
      </scroll-view>
      <view class="foot">
        <text class="disclaimer">内容由 AI 生成，仅供参考</text>
        <text v-if="status === 'done' && content" class="copy" @click="copy">复制</text>
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.sheet-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  background: rgba(0, 0, 0, 0.4);
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.sheet {
  width: 100%;
  max-width: 750px;
  box-sizing: border-box;
  background: $lemon-bg;
  border-radius: 32rpx 32rpx 0 0;
  padding: 28rpx 32rpx calc(20rpx + env(safe-area-inset-bottom));
  display: flex;
  flex-direction: column;
  height: 75vh;
}
.sheet-head {
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  margin-bottom: 20rpx;
}
.sheet-title {
  font-size: 32rpx;
  font-weight: 700;
}
.close {
  position: absolute;
  right: 0;
  padding: 8rpx 12rpx;
  font-size: 32rpx;
  color: $lemon-muted;
}
.q-brief {
  display: flex;
  flex-direction: column;
  gap: 8rpx;
  padding: 18rpx 22rpx;
  margin-bottom: 20rpx;
  border-radius: 18rpx;
  background: $lemon-subtle;
}
.q-stem {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 25rpx;
  line-height: 1.6;
  color: $lemon-muted;
}
.q-answer {
  font-size: 25rpx;
  font-weight: 600;
  color: $lemon-success;
}
.body {
  flex: 1;
  min-height: 0;
}
.ai-text {
  padding: 26rpx 28rpx;
  border-radius: 20rpx;
  background: $lemon-surface;
  font-size: calc(29rpx * var(--fs, 1));
  line-height: 1.8;
  color: $lemon-text;
  white-space: pre-wrap;
  word-break: break-all;
}
.cursor {
  color: $lemon-muted-light;
  animation: blink 1s steps(1) infinite;
}
@keyframes blink {
  50% {
    opacity: 0;
  }
}
.thinking,
.failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 24rpx;
  padding: 120rpx 0;
  font-size: 27rpx;
}
.dots {
  display: flex;
  gap: 14rpx;
}
.dot {
  width: 16rpx;
  height: 16rpx;
  border-radius: 50%;
  background: $lemon-muted-light;
  animation: bounce 1.2s infinite ease-in-out;
}
.dot:nth-child(2) {
  animation-delay: 0.15s;
}
.dot:nth-child(3) {
  animation-delay: 0.3s;
}
@keyframes bounce {
  0%,
  80%,
  100% {
    transform: scale(0.6);
    opacity: 0.4;
  }
  40% {
    transform: scale(1);
    opacity: 1;
  }
}
.retry {
  margin: 0;
  padding: 0 56rpx;
  height: 68rpx;
  line-height: 68rpx;
  border-radius: 999rpx;
  font-size: 27rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.foot {
  display: flex;
  align-items: center;
  margin-top: 18rpx;
}
.disclaimer {
  font-size: 22rpx;
  color: $lemon-muted-light;
}
.copy {
  margin-left: auto;
  padding: 8rpx 0 8rpx 24rpx;
  font-size: 26rpx;
  color: $lemon-text;
  font-weight: 500;
}
</style>
