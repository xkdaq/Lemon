<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { openAi, pollAi } from '@/api/ai'
import { ApiError } from '@/utils/request'
import { lockPageScroll, unlockPageScroll } from '@/utils/scrollLock'

/**
 * AI 解析底部弹框：打开时请求本题的 AI 解析。
 * 已有缓存直接显示；还没生成过时后台开始生成，这里每秒取一次最新内容，边生成边显示。
 * 弹框会盖住题目，顶部简单列一下题干和选项（正确的标绿），点一下可展开看全。
 */
const props = defineProps<{
  sessionId: number
  /** 要看的题；null 时关闭 */
  questionId: number | null
  /** 顶部提示用：题干纯文本、正确答案、选项 */
  stemText?: string
  answerText?: string
  options?: { key: string; content: string; correct: boolean }[]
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
/** 顶部题目是否展开（默认题干两行、选项各一行） */
const expanded = ref(false)
/** 收起时题干换行并成空格，两行里多放点字（小程序的 text 会把换行原样显示） */
const stemShown = computed(() => (expanded.value ? props.stemText : props.stemText?.replace(/\s*\n\s*/g, ' ')) ?? '')
let timer: ReturnType<typeof setTimeout> | undefined
/** 每次打开递增，旧请求回来时丢弃 */
let seq = 0
let startedAt = 0

watch(
  () => props.questionId,
  (id) => {
    stop()
    expanded.value = false
    if (id != null) load(id)
  },
  { immediate: true },
)
// 打开时锁住后面的页面（H5），关闭 / 页面卸载时解锁
let locked = false
watch(
  visible,
  (v) => {
    if (v && !locked) lockPageScroll()
    else if (!v && locked) unlockPageScroll()
    locked = v
  },
  { immediate: true },
)
onUnmounted(() => {
  stop()
  if (locked) unlockPageScroll()
  locked = false
})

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
      <!-- 展开 / 收起时重建：iOS 上滚动区内容变长后可能认不出能滚 -->
      <scroll-view
        v-if="stemText"
        :key="expanded ? 'open' : 'closed'"
        scroll-y
        class="q-brief"
        :class="{ expanded }"
        @click="expanded = !expanded"
      >
        <view class="q-inner">
          <text class="q-stem">{{ stemShown }}</text>
          <view v-if="options?.length" class="q-options">
            <view v-for="o in options" :key="o.key" class="q-option" :class="{ correct: o.correct }">
              <text class="q-key">{{ o.key }}</text>
              <text class="q-text">{{ o.content }}</text>
              <text v-if="o.correct" class="q-mark">✓</text>
            </view>
          </view>
          <text v-else-if="answerText" class="q-answer">正确答案：{{ answerText }}</text>
          <text class="q-toggle">{{ expanded ? '收起' : '展开题目' }}</text>
        </view>
      </scroll-view>
      <scroll-view scroll-y class="body" :scroll-top="scrollTop" :scroll-with-animation="false">
        <!-- body-inner 始终比滚动区高一点：iOS 上滚动区创建时内容不够长、之后内容再变长，会认不出可以滚动，手势就落到底下的页面 -->
        <view class="body-inner">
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
  flex-shrink: 0;
  margin-bottom: 20rpx;
  border-radius: 18rpx;
  background: $lemon-subtle;
}
/* 展开后最多占小半屏，再长就在里面滚动，下面的 AI 解析始终露出来 */
.q-brief.expanded {
  max-height: 32vh;
}
.q-inner {
  display: flex;
  flex-direction: column;
  gap: 6rpx;
  padding: 16rpx 22rpx 12rpx;
  font-size: 24rpx;
  line-height: 1.6;
  color: $lemon-muted;
}
.q-stem {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.q-options {
  display: flex;
  flex-direction: column;
  gap: 2rpx;
  margin-top: 4rpx;
}
.q-option {
  display: flex;
  align-items: flex-start;
  gap: 12rpx;
}
.q-key {
  flex-shrink: 0;
  width: 26rpx;
  font-weight: 600;
}
.q-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.q-mark {
  flex-shrink: 0;
  font-weight: 700;
}
.q-option.correct {
  color: $lemon-success;
  font-weight: 600;
}
.expanded .q-stem {
  display: block;
  overflow: visible;
  white-space: pre-wrap;
}
.expanded .q-text {
  white-space: normal;
  word-break: break-all;
}
.q-answer {
  font-weight: 600;
  color: $lemon-success;
}
.q-toggle {
  align-self: flex-end;
  font-size: 22rpx;
  color: $lemon-muted-light;
}
.body {
  flex: 1;
  min-height: 0;
}
/* H5：滚到头时不再带着后面的页面滚；iOS 13 起默认就有惯性滚动，去掉旧的 touch 滚动避免滚动区失效 */
.body :deep(.uni-scroll-view),
.q-brief :deep(.uni-scroll-view) {
  overscroll-behavior: contain;
  -webkit-overflow-scrolling: auto;
}
.body-inner {
  min-height: calc(100% + 2px);
}
.ai-text {
  padding: 24rpx 26rpx;
  border-radius: 20rpx;
  background: $lemon-surface;
  font-size: calc(27rpx * var(--fs, 1));
  line-height: 1.75;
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
