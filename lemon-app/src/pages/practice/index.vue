<script setup lang="ts">
import { confirmModal } from '@/utils/modal'
import { computed, getCurrentInstance, reactive, ref } from 'vue'
import { onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import * as api from '@/api/practice'
import { Mode, QType, isPracticeLike, modeByName, modeLabel, qTypeLabel, type QuestionItem, type Session } from '@/api/practice'
import { startPractice as startCollectionPractice, type Kind } from '@/api/collection'
import { formatSeconds, renderHtml, splitMaterial } from '@/utils/html'
import { isLoggedIn } from '@/utils/auth'
import { getAutoNext, getFontScale, getLongPressExclude } from '@/utils/settings'
import { ApiError, NEED_ACTIVATION } from '@/utils/request'
import { goActivate } from '@/utils/access'
import { showActivation } from '@/utils/features'
import { NOTE_SAVED, type Note, type NoteSavedEvent } from '@/api/note'
import NoteSheet from '@/components/NoteSheet.vue'
import AiSheet from '@/components/AiSheet.vue'
import DraftPad from '@/components/DraftPad.vue'
import { assetUrl } from '@/utils/html'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()
const instance = getCurrentInstance()

/**
 * 做题页。三种模式共用：
 * - 练习：选完即判（多选需点“确认”），答对自动下一题，答错停留看解析
 * - 背题：直接显示答案和解析
 * - 考试：选项可反复修改，自动保存草稿；倒计时结束自动交卷
 * 已结束的会话以只读方式打开（结果页“查看解析”进入）。
 */
const CHUNK = 20
/** 设置里的做题字号（题干、选项、解析按比例放大） */
const fontScale = getFontScale()
const autoNext = getAutoNext()
/** 设置里的「多选题长按排除选项」，默认关 */
const longPressExclude = getLongPressExclude()

const session = ref<Session>()
const questions = reactive<Record<number, QuestionItem>>({})
const index = ref(0)
/** 当前题的选择（未提交）或考试草稿 */
const selection = ref<string[]>([])
/** 主观题：练习模式下是否已展开参考答案 */
const showReference = ref(false)
const submitting = ref(false)
const cardVisible = ref(false)
/** 草稿纸（盖在题目上的画板）是否打开 */
const draftVisible = ref(false)
const remaining = ref<number | null>(null)
let timer: ReturnType<typeof setInterval> | undefined
let progressTimer: ReturnType<typeof setTimeout> | undefined
let shownAt = Date.now()

const mode = computed(() => session.value?.mode ?? Mode.PRACTICE)
const readonly = computed(() => session.value?.status !== 0)
const ids = computed(() => session.value?.questionIds ?? [])
const currentId = computed(() => ids.value[index.value])
const current = computed<QuestionItem | undefined>(() => questions[currentId.value])
/** 材料题小题：材料单独放进限高框，小题题干接在框下面 */
const stemParts = computed(() => splitMaterial(current.value?.stem))

// 材料框高度（px）：拖动框下面的把手调整，换题保留，并存到本地，下次打开沿用
const MATERIAL_HEIGHT_KEY = 'materialHeight'
const windowHeight = (uni.getWindowInfo?.() ?? uni.getSystemInfoSync()).windowHeight || 640
const MATERIAL_MIN = 80
const MATERIAL_MAX = Math.round(windowHeight * 0.75)
function clampMaterial(h: number) {
  return Math.min(MATERIAL_MAX, Math.max(MATERIAL_MIN, Math.round(h)))
}
const materialHeight = ref(clampMaterial(Number(uni.getStorageSync(MATERIAL_HEIGHT_KEY)) || windowHeight * 0.4))
/** 材料框上下内边距（28rpx + 60rpx）：框的 max-height 只管内容区，量出来的高度要减掉它 */
const MATERIAL_PAD = uni.upx2px(88)

/*
 * 拖动把手调材料框高度。
 * - 小程序：拖动全在视图层的 WXS 里做（下面 <script module="materialDrag">），每一下不用经过逻辑层、不触发页面重新渲染，
 *   真机上才跟手；松手时这里量一下框的实际高度，记下来
 * - 网页端：页面和脚本在同一个线程，直接改 materialHeight
 * 两边都从框「实际显示的高度」开始拖，最高只到材料本身的高度：以前存的高度比材料还高时，往回拖要先拖过多出来的那段才有反应，像卡住了
 */
let dragStartY = 0
let dragStartHeight = 0
let dragMax = MATERIAL_MAX
function onHandleStart(e: TouchEvent) {
  dragStartY = e.touches[0].clientY
  dragStartHeight = materialHeight.value
  dragMax = MATERIAL_MAX
  // #ifdef H5
  const box = document.querySelector<HTMLElement>('.practice .material')
  const inner = document.querySelector<HTMLElement>('.practice .material-inner')
  if (box && inner) {
    dragMax = Math.max(MATERIAL_MIN, Math.min(MATERIAL_MAX, inner.getBoundingClientRect().height))
    dragStartHeight = Math.min(dragMax, box.getBoundingClientRect().height - MATERIAL_PAD)
  }
  // #endif
}
function onHandleMove(e: TouchEvent) {
  materialHeight.value = Math.min(dragMax, clampMaterial(dragStartHeight + e.touches[0].clientY - dragStartY))
}
function onHandleEnd() {
  uni.setStorageSync(MATERIAL_HEIGHT_KEY, materialHeight.value)
}
/**
 * 小程序：WXS 拖完松手，读框现在的 max-height（WXS 拖动时改的就是它）同步回 materialHeight 并存起来，
 * 不同步的话下次重新渲染会把高度改回去。只点一下没拖时 max-height 没变，什么也不做
 */
function onWxsDragEnd() {
  uni.createSelectorQuery().in(instance?.proxy).select('.material').fields({ computedStyle: ['max-height', 'maxHeight'] }, (r) => {
    const style = (r ?? {}) as Record<string, string>
    const h = parseFloat(style['max-height'] ?? style.maxHeight)
    if (!h || Math.round(h) === materialHeight.value) return
    materialHeight.value = clampMaterial(h)
    uni.setStorageSync(MATERIAL_HEIGHT_KEY, materialHeight.value)
  }).exec()
}
const myAnswer = computed(() => session.value?.answers[String(currentId.value)])
/** 背诵题：主观题没有参考答案，题干本身就是要背的内容（考试未交卷时拿不到解析，不按背诵题处理） */
const isCard = computed(() => current.value?.type === QType.SUBJECTIVE && !current.value.analysis
  && !(mode.value === Mode.EXAM && !readonly.value))
/** 是否显示答案和解析 */
const revealed = computed(() => !!current.value?.answer || isCard.value
  || (current.value?.type === QType.SUBJECTIVE && !!current.value?.analysis
    && (mode.value === Mode.RECITE || readonly.value || !!myAnswer.value || showReference.value)))
const isLast = computed(() => index.value >= ids.value.length - 1)

// ==================== 加载 ====================

type Query = Record<string, string | undefined>
let pageQuery: Query = {}
let loading = false

onLoad((query) => {
  pageQuery = (query ?? {}) as Query
  uni.$on(NOTE_SAVED, onNoteSaved)
  init()
})

// 从登录页回来时（首次加载因未登录失败），重新加载
onShow(() => {
  if (!session.value && !loading && isLoggedIn()) {
    init()
  }
})

async function init() {
  const query = pageQuery
  if (!isLoggedIn()) {
    uni.navigateTo({ url: '/pages/login/index' })
    return
  }
  loading = true
  try {
    let s: Session
    if (query?.sessionId) {
      s = await api.getSession(Number(query.sessionId))
    } else if (query?.kind) {
      // 错题重练 / 收藏练习：按范围新建会话，可指定从哪道题开始
      const num = (v?: string) => (v ? Number(v) : undefined)
      s = await startCollectionPractice(query.kind as Kind, {
        moduleId: num(query.moduleId), bankId: num(query.bankId), courseId: num(query.courseId), chapterId: num(query.chapterId),
        firstQuestionId: num(query.questionId),
      })
    } else {
      const m = modeByName[query?.mode ?? 'practice'] ?? Mode.PRACTICE
      const section = query?.section ? decodeURIComponent(query.section) : undefined
      s = await api.startSession(Number(query?.chapterId), m, query?.restart === '1', section)
      // 有进度直接续上（不弹确认框：部分 iOS 内置浏览器在页面还没渲染时弹框，点按钮后页面会一直闪），
      // 顶部给「重新开始」
      resumed.value = s.status === 0 && (s.answeredCount > 0 || s.currentIndex > 0) && query?.restart !== '1'
    }
    session.value = s
    uni.setNavigationBarTitle({ title: s.chapterName || modeLabel[s.mode] })
    const start = Number(query?.index ?? (s.status === 0 ? s.currentIndex : 0))
    await goTo(Math.min(Math.max(start, 0), s.questionIds.length - 1))
    startTimer()
    if (resumed.value && s.currentIndex > 0) {
      uni.showToast({ title: `从第 ${s.currentIndex + 1} 题继续`, icon: 'none' })
    }
  } catch (e) {
    // 未登录时请求层已跳转登录页，这里不能再返回，否则会把登录页关掉
    if (e instanceof ApiError && e.code === NEED_ACTIVATION) {
      // 请求层已弹出「需要激活」，直接回到上一页
      uni.navigateBack()
    } else if (!(e instanceof ApiError && e.code === 401)) {
      setTimeout(() => uni.navigateBack(), 1200)
    }
  } finally {
    loading = false
  }
}

/** 这次是接着上次的进度做（显示「重新开始」） */
const resumed = ref(false)

/** 重新开始：清空本次作答，从第 1 题开始 */
async function restart() {
  const s = session.value
  if (!s || !s.chapterId || readonly.value) return
  const { confirm } = await confirmModal({
    title: '重新开始？',
    content: '这次的作答会清空，从第 1 题开始',
    confirmText: '重新开始',
  })
  if (!confirm) return
  const ns = await api.startSession(s.chapterId, s.mode, true, s.section ?? undefined)
  clearInterval(timer)
  remaining.value = null
  Object.keys(questions).forEach((k) => delete questions[Number(k)])
  session.value = ns
  resumed.value = false
  await goTo(0)
  startTimer()
}

onUnload(() => {
  uni.$off(NOTE_SAVED, onNoteSaved)
  clearInterval(timer)
  clearTimeout(progressTimer)
})

/** 确保第 i 题所在的一批题目已加载 */
async function ensureLoaded(i: number) {
  const from = Math.floor(i / CHUNK) * CHUNK
  const batch = ids.value.slice(from, from + CHUNK).filter((id) => !questions[id])
  if (batch.length && session.value) {
    const list = await api.getQuestions(session.value.id, batch)
    list.forEach((q) => (questions[q.id] = q))
  }
}

async function goTo(i: number) {
  if (i < 0 || i >= ids.value.length) {
    return
  }
  await ensureLoaded(i)
  index.value = i
  showReference.value = false
  longPressed = false
  // 考试：恢复已保存的草稿；练习：恢复已提交的答案（用于高亮）
  selection.value = (myAnswer.value?.a ?? '').split('').filter((c) => /[A-Z]/.test(c))
  shownAt = Date.now()
  cardVisible.value = false
  // 预加载下一批
  if (i + 1 < ids.value.length) {
    ensureLoaded(i + 1)
  }
  if (!readonly.value) {
    clearTimeout(progressTimer)
    progressTimer = setTimeout(() => session.value && api.saveProgress(session.value.id, i), 800)
  }
}

// ==================== 笔记 ====================

/** 正在编辑笔记的题目（底部弹框） */
const noteQid = ref<number | null>(null)
function openNote() {
  if (current.value) noteQid.value = current.value.id
}
function onNoteSheetSaved(note: Note | null) {
  const id = noteQid.value
  noteQid.value = null
  if (id == null) return
  if (questions[id]) questions[id].note = note
  // 通知「我的笔记」列表刷新
  uni.$emit(NOTE_SAVED, { questionId: id, note } as NoteSavedEvent)
}

function onNoteSaved(e: NoteSavedEvent) {
  const q = questions[e.questionId]
  if (q) q.note = e.note
}

/** 复制解析：去掉格式，只复制文字（含正确答案） */
function copyAnalysis() {
  const q = current.value
  if (!q?.analysis) return
  const text = htmlText(q.analysis)
  const ans = q.type !== QType.SUBJECTIVE && q.answer ? `正确答案：${answerText(q)}\n` : ''
  uni.setClipboardData({ data: ans + text, success: () => uni.showToast({ title: '解析已复制', icon: 'none' }) })
}

// ==================== AI 解析 ====================

/** 正在看 AI 解析的题目（底部弹框） */
const aiQid = ref<number | null>(null)
const aiQuestion = computed(() => (aiQid.value != null ? questions[aiQid.value] : undefined))
/** AI 弹框顶部列出的选项，正确的标出来 */
const aiOptions = computed(() => {
  const q = aiQuestion.value
  if (!q) return []
  return q.options.map((o) => ({ key: o.key, content: o.content, correct: !!q.answer?.includes(o.key) }))
})
function openAi() {
  if (current.value?.ai && revealed.value) aiQid.value = current.value.id
}

function htmlText(html: string) {
  return html
    .replace(/<br\s*\/?>/gi, '\n')
    .replace(/<\/(p|div|li|h[1-6]|blockquote|tr)>/gi, '\n')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&amp;/g, '&')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

function previewNote(i: number) {
  const n = current.value?.note
  if (n) uni.previewImage({ urls: n.images.map(assetUrl), current: i })
}

// ==================== 练习 / 背题切换 ====================

/** 章节练习和背题可以互相切换（考试、错题重练、收藏练习、打卡、只读回看不行） */
const canSwitch = computed(() => !readonly.value && !!session.value?.chapterId
  && (mode.value === Mode.PRACTICE || mode.value === Mode.RECITE))
let switching = false

/**
 * 切到另一种模式：该章节（小节）在那个模式下有未完成的会话就续上，否则新开；停在当前这道题。
 * 题目详情要重新取（练习模式不提前返回答案）。
 */
async function switchMode(target: number) {
  const s = session.value
  if (!s || !canSwitch.value || target === s.mode || switching) return
  switching = true
  const qid = currentId.value
  const at = index.value
  try {
    const ns = await api.startSession(s.chapterId!, target, false, s.section ?? undefined)
    Object.keys(questions).forEach((k) => delete questions[Number(k)])
    session.value = ns
    const i = ns.questionIds.indexOf(qid)
    await goTo(i >= 0 ? i : Math.min(at, ns.questionIds.length - 1))
  } finally {
    switching = false
  }
}

// ==================== 作答 ====================

function onTapOption(key: string) {
  const q = current.value
  if (!q || readonly.value || mode.value === Mode.RECITE || submitting.value) {
    return
  }
  if (longPressed) {
    longPressed = false // 长按排除后松手，H5 可能还会补一次点击，忽略
    if (canExclude.value) return
  }
  if (isExcluded(key)) {
    uni.showToast({ title: '已排除，长按可恢复', icon: 'none' })
    return
  }
  if (mode.value === Mode.EXAM) {
    selection.value = q.type === QType.MULTIPLE ? toggle(selection.value, key) : [key]
    saveExamDraft()
    return
  }
  if (myAnswer.value) {
    return // 练习模式已作答，不能改
  }
  if (q.type === QType.MULTIPLE) {
    selection.value = toggle(selection.value, key)
  } else {
    selection.value = [key]
    submitPractice(key)
  }
}

function toggle(list: string[], key: string) {
  return list.includes(key) ? list.filter((k) => k !== key) : [...list, key].sort()
}

async function submitPractice(answer: string) {
  const s = session.value
  const q = current.value
  if (!s || !q) return
  submitting.value = true
  try {
    const r = await api.submitAnswer(s.id, q.id, answer, Date.now() - shownAt)
    s.answers[String(q.id)] = { a: q.type === QType.SUBJECTIVE ? answer : answer.split('').sort().join(''), c: r.correct ? 1 : 0 }
    s.answeredCount = r.answeredCount
    s.correctCount = r.correctCount
    q.answer = r.answer ?? undefined
    q.analysis = r.analysis ?? undefined
    // 答对自动下一题（可在设置里关闭）；答错停留看解析
    if (autoNext && r.correct && q.type !== QType.SUBJECTIVE && !isLast.value) {
      setTimeout(() => {
        if (currentId.value === q.id) goTo(index.value + 1)
      }, 600)
    }
  } finally {
    submitting.value = false
  }
}

let draftChain: Promise<unknown> = Promise.resolve()
/** 考试草稿按顺序保存，避免快速切换选项时请求乱序 */
function saveExamDraft() {
  const s = session.value
  const q = current.value
  if (!s || !q) return
  const answer = selection.value.join('')
  if (answer) {
    s.answers[String(q.id)] = { a: answer, c: null }
  } else {
    delete s.answers[String(q.id)]
  }
  draftChain = draftChain.then(() => api.submitAnswer(s.id, q.id, answer)).then((r) => {
    s.answeredCount = r.answeredCount
  }).catch(() => undefined)
}

// ==================== 多选题长按排除 ====================

/**
 * 练习时（错题重练、收藏练习、打卡也算）多选题还没交答案时，长按选项变灰表示排除，再长按恢复；
 * 设置里开了才有。排除的选项点了不选中，交了答案后按正常对错显示。每道题各记各的，只在内存里。
 */
const canExclude = computed(() => longPressExclude && current.value?.type === QType.MULTIPLE
  && isPracticeLike(mode.value) && !readonly.value && !myAnswer.value)
const excluded = reactive<Record<number, string[]>>({})
/** 刚长按过：松手后那次点击不算选择 */
let longPressed = false

/** 每次按下选项先清掉上一次长按的标记（小程序长按后不会有点击来清它） */
function onOptionPress() {
  longPressed = false
}

function isExcluded(key: string) {
  return canExclude.value && !!excluded[currentId.value]?.includes(key)
}

function toggleExclude(key: string) {
  if (!canExclude.value) return
  longPressed = true
  const id = currentId.value
  const list = excluded[id] ?? []
  if (list.includes(key)) {
    excluded[id] = list.filter((k) => k !== key)
  } else {
    excluded[id] = [...list, key]
    selection.value = selection.value.filter((k) => k !== key)
  }
  uni.vibrateShort?.({ fail: () => undefined })
}

// ==================== 选项样式 ====================

function optionClass(key: string) {
  const q = current.value
  if (!q) return ''
  const correctKeys = q.answer ?? ''
  const mine = myAnswer.value?.a ?? ''
  if (revealed.value && q.answer) {
    if (correctKeys.includes(key)) return 'is-correct'
    if (mine.includes(key) || selection.value.includes(key)) return 'is-wrong'
    return ''
  }
  if (isExcluded(key)) return 'is-excluded'
  return selection.value.includes(key) ? 'is-selected' : ''
}

/** 答案展示：判断题显示“正确 / 错误”，其余显示字母 */
function answerText(q: QuestionItem, keys = q.answer) {
  if (q.type === QType.JUDGE) {
    return q.options.find((o) => o.key === keys)?.content ?? keys
  }
  return keys
}

// ==================== 收藏 / 答题卡 / 交卷 ====================

async function toggleFavorite() {
  const q = current.value
  if (!q) return
  if (q.favorited) {
    await api.unfavorite(q.id)
  } else {
    await api.favorite(q.id)
  }
  q.favorited = !q.favorited
  uni.showToast({ title: q.favorited ? '已收藏' : '已取消收藏', icon: 'none' })
}

function reportError() {
  if (current.value && !current.value.deleted) {
    uni.navigateTo({ url: `/pages/feedback/index?questionId=${current.value.id}` })
  }
}

/** 答题卡格子状态 */
function cardClass(id: number, i: number) {
  const a = session.value?.answers[String(id)]
  const cls = [i === index.value ? 'is-current' : '']
  if (a) {
    cls.push(a.c === 1 ? 'is-correct' : a.c === 0 ? 'is-wrong' : 'is-answered')
  }
  return cls.join(' ')
}

async function finish() {
  const s = session.value
  if (!s || submitting.value) return
  if (readonly.value) {
    uni.redirectTo({ url: `/pages/practice/result?sessionId=${s.id}` })
    return
  }
  const unanswered = s.questionIds.length - Object.keys(s.answers).length
  if (mode.value !== Mode.RECITE) {
    const { confirm } = await confirmModal({
      title: mode.value === Mode.EXAM ? '确认交卷？' : '结束练习？',
      content: unanswered > 0 ? `还有 ${unanswered} 题未作答` : '已全部作答',
      confirmText: mode.value === Mode.EXAM ? '交卷' : '结束',
    })
    if (!confirm) return
  }
  await doSubmit()
}

async function doSubmit() {
  const s = session.value
  if (!s) return
  submitting.value = true
  try {
    clearInterval(timer)
    await draftChain
    await api.submitSession(s.id)
    if (mode.value === Mode.RECITE) {
      uni.navigateBack()
    } else {
      uni.redirectTo({ url: `/pages/practice/result?sessionId=${s.id}` })
    }
  } finally {
    submitting.value = false
  }
}

function startTimer() {
  const s = session.value
  if (!s || s.mode !== Mode.EXAM || s.status !== 0 || s.remainingSeconds == null) return
  const deadline = Date.now() + s.remainingSeconds * 1000
  const tick = () => {
    remaining.value = Math.round((deadline - Date.now()) / 1000)
    if (remaining.value <= 0) {
      clearInterval(timer)
      uni.showToast({ title: '考试时间到，自动交卷', icon: 'none' })
      doSubmit()
    }
  }
  tick()
  timer = setInterval(tick, 1000)
}

// ==================== 左右滑动切题 ====================

let touchX = 0
let touchY = 0
function onTouchStart(e: TouchEvent) {
  touchX = e.changedTouches[0].clientX
  touchY = e.changedTouches[0].clientY
}
function onTouchEnd(e: TouchEvent) {
  const dx = e.changedTouches[0].clientX - touchX
  const dy = e.changedTouches[0].clientY - touchY
  if (Math.abs(dx) > 70 && Math.abs(dx) > Math.abs(dy) * 1.5) {
    goTo(index.value + (dx < 0 ? 1 : -1))
  }
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view v-if="session" class="practice" :style="{ '--fs': fontScale }">
    <!-- 顶部信息 -->
    <view class="topbar">
      <view v-if="canSwitch" class="mode-switch">
        <text class="seg" :class="{ on: mode === Mode.PRACTICE }" @click="switchMode(Mode.PRACTICE)">练习</text>
        <text class="seg" :class="{ on: mode === Mode.RECITE }" @click="switchMode(Mode.RECITE)">背题</text>
      </view>
      <text v-else class="mode-tag" :class="`mode-${session.mode}`">{{ modeLabel[session.mode] }}</text>
      <text v-if="readonly" class="muted">（已结束 · 查看解析）</text>
      <text class="progress">{{ index + 1 }} / {{ ids.length }}</text>
      <text v-if="resumed && !readonly" class="restart" @click="restart">重新开始</text>
      <text v-if="remaining !== null" class="timer" :class="{ urgent: remaining < 300 }">⏱ {{ formatSeconds(remaining) }}</text>
    </view>

    <!-- 未激活的试做 -->
    <view v-if="session.trial" class="trial-tip" @click="showActivation && goActivate(session.moduleId)">
      <text>试做本章前 {{ ids.length }} 题{{ showActivation ? '，激活后可刷全部题目' : '' }}</text>
      <text v-if="showActivation" class="trial-link">去激活 ›</text>
    </view>

    <!-- 题目 -->
    <view class="question-wrap" @touchstart="onTouchStart" @touchend="onTouchEnd">
      <view v-if="current?.deleted" class="card muted">该题已被删除</view>
      <view v-else-if="current" class="card question">
        <!--
          材料题：材料铺在卡片顶部当底层，限高、在框内滚动；下面的题目做成一块带阴影的面板压在材料底边上，
          面板顶部的把手上下拖可调材料高度。key 随材料变化，换材料时滚回顶部，同一材料的几道小题之间保留阅读位置
        -->
        <template v-if="stemParts.material">
          <view :key="stemParts.key" class="material" :style="{ maxHeight: materialHeight + 'px' }">
            <view class="material-inner"><rich-text :nodes="renderHtml(stemParts.material)" /></view>
          </view>
          <!-- #ifdef MP-WEIXIN -->
          <!-- 小程序：按下、拖动交给视图层 WXS（materialDrag），松手回到逻辑层记下高度 -->
          <view
            v-if="stemParts.long"
            class="sheet-edge draggable"
            :data-h="materialHeight"
            :data-min="MATERIAL_MIN"
            :data-max="MATERIAL_MAX"
            :data-pad="MATERIAL_PAD"
            @touchstart="materialDrag.start"
            @touchmove="materialDrag.move"
            @touchend.stop="onWxsDragEnd"
            @touchcancel.stop="onWxsDragEnd"
          >
            <view class="grip"><text class="grip-arrow">⇅</text><view class="grip-lines"><view /><view /><view /></view></view>
          </view>
          <!-- #endif -->
          <!-- #ifndef MP-WEIXIN -->
          <view
            v-if="stemParts.long"
            class="sheet-edge draggable"
            @touchstart.stop="onHandleStart"
            @touchmove.stop.prevent="onHandleMove"
            @touchend.stop="onHandleEnd"
            @touchcancel.stop="onHandleEnd"
          >
            <view class="grip"><text class="grip-arrow">⇅</text><view class="grip-lines"><view /><view /><view /></view></view>
          </view>
          <!-- #endif -->
          <view v-else class="sheet-edge" />
        </template>
        <view class="q-head">
          <text class="q-type">{{ qTypeLabel[current.type] }}</text>
          <text v-if="mode === Mode.EXAM && current.score" class="muted">{{ current.score }} 分</text>
        </view>
        <rich-text class="stem" :nodes="renderHtml(stemParts.body)" />

        <!-- 客观题选项 -->
        <!--
          多选题能长按排除时，选项多绑长按：小程序绑了 longpress 后按久了松手不再触发点击，
          所以不能排除时用不绑长按的那份，免得按得慢一点就选不上
        -->
        <view v-if="current.type !== QType.SUBJECTIVE && canExclude" class="options">
          <view
            v-for="o in current.options"
            :key="o.key"
            class="option excludable"
            :class="optionClass(o.key)"
            @touchstart="onOptionPress"
            @longpress="toggleExclude(o.key)"
            @click="onTapOption(o.key)"
          >
            <text class="option-key">{{ o.key }}</text>
            <text class="option-content">{{ o.content }}</text>
          </view>
        </view>
        <view v-else-if="current.type !== QType.SUBJECTIVE" class="options">
          <view
            v-for="o in current.options"
            :key="o.key"
            class="option"
            :class="optionClass(o.key)"
            @click="onTapOption(o.key)"
          >
            <text class="option-key">{{ current.type === QType.JUDGE ? (o.key === 'A' ? '✓' : '✗') : o.key }}</text>
            <text class="option-content">{{ o.content }}</text>
          </view>
        </view>

        <!-- 多选确认 -->
        <button
          v-if="current.type === QType.MULTIPLE && mode !== Mode.EXAM && mode !== Mode.RECITE && !readonly && !myAnswer"
          class="primary-btn"
          :disabled="!selection.length || submitting"
          @click="submitPractice(selection.join(''))"
        >确认答案</button>

        <!-- 主观题 -->
        <view v-if="current.type === QType.SUBJECTIVE" class="subjective">
          <view v-if="mode === Mode.EXAM && !readonly" class="tip">主观题不计分，请在纸上作答，交卷后可查看参考答案。</view>
          <button
            v-else-if="isPracticeLike(mode) && !readonly && !myAnswer && !showReference && !isCard"
            class="primary-btn ghost"
            @click="showReference = true"
          >查看参考答案</button>
        </view>

        <!-- 答案与解析 -->
        <view v-if="revealed" class="analysis">
          <view v-if="current.type !== QType.SUBJECTIVE" class="answer-line">
            <text>正确答案：</text><text class="right">{{ answerText(current) }}</text>
            <template v-if="myAnswer?.a">
              <text class="gap">你的答案：</text>
              <text :class="myAnswer.c === 1 ? 'right' : myAnswer.c === 0 ? 'wrong' : ''">{{ answerText(current, myAnswer.a) }}</text>
            </template>
          </view>
          <view v-if="current.stat" class="stat-line">
            全站作答 {{ current.stat.answerCount.toLocaleString() }} 次 · 正确率 {{ current.stat.correctRate }}%
          </view>
          <text v-if="isCard" class="muted">背诵题：熟读上面的内容，背下来后自评</text>
          <template v-else>
            <view class="analysis-head">
              <text class="analysis-title">{{ current.type === QType.SUBJECTIVE ? '参考答案' : '解析' }}</text>
              <text v-if="current.analysis" class="copy-btn" @click="copyAnalysis">复制解析</text>
              <view v-if="current.ai" class="ai-btn" :class="{ alone: !current.analysis }" @click="openAi">
                <text class="ai-spark">✦</text><text>AI解析</text>
              </view>
            </view>
            <rich-text v-if="current.analysis" :nodes="renderHtml(current.analysis)" />
            <text v-else class="muted">暂无解析</text>
          </template>

          <!-- 主观题自评 -->
          <view v-if="current.type === QType.SUBJECTIVE && isPracticeLike(mode) && !readonly && !myAnswer" class="self-assess">
            <text class="muted">{{ isCard ? '背下来了吗？' : '对照参考答案，你掌握了吗？' }}</text>
            <view class="self-btns">
              <button class="assess-btn wrong" :disabled="submitting" @click="submitPractice('0')">没掌握</button>
              <button class="assess-btn right" :disabled="submitting" @click="submitPractice('1')">掌握了</button>
            </view>
          </view>
          <view v-if="current.type === QType.SUBJECTIVE && myAnswer" class="muted assessed">
            自评：{{ myAnswer.a === '1' ? '掌握了' : '没掌握（已加入错题集）' }}
          </view>
        </view>
      </view>
      <view v-else class="card muted loading">加载中…</view>
      <!-- 笔记（只有自己看得到）：看到答案解析后才显示，考试中不显示 -->
      <view v-if="current && !current.deleted && revealed" class="card note-card" @click="openNote">
        <view class="note-head">
          <text class="note-title">笔记</text>
          <text class="note-action">{{ current.note ? '编辑' : '写笔记' }} ›</text>
        </view>
        <template v-if="current.note">
          <view v-if="current.note.content" class="note-text">{{ current.note.content }}</view>
          <view v-if="current.note.images.length" class="note-imgs">
            <image v-for="(u, i) in current.note.images" :key="u" class="note-img" :src="assetUrl(u)" mode="aspectFill" @click.stop="previewNote(i)" />
          </view>
        </template>
      </view>
    </view>

    <!-- 底部操作 -->
    <view class="bottombar">
      <view class="bar-item" @click="toggleFavorite">
        <view class="ic" :class="current?.favorited ? 'ic-star-fill' : 'ic-star'" />
        <text class="bar-label" :class="{ fav: current?.favorited }">收藏</text>
      </view>
      <view class="bar-item" @click="reportError">
        <view class="ic ic-edit" />
        <text class="bar-label">纠错</text>
      </view>
      <view class="bar-item" @click="cardVisible = true">
        <view class="ic ic-grid" />
        <text class="bar-label">答题卡</text>
      </view>
      <view class="bar-item" @click="draftVisible = true">
        <view class="ic ic-draft" />
        <text class="bar-label">草稿</text>
      </view>
      <button class="nav-btn" :disabled="index === 0" @click="goTo(index - 1)">上一题</button>
      <button v-if="!isLast" class="nav-btn primary" @click="goTo(index + 1)">下一题</button>
      <button v-else class="nav-btn primary" :disabled="submitting" @click="finish">
        {{ readonly ? '查看结果' : mode === Mode.EXAM ? '交卷' : mode === Mode.RECITE ? '完成' : '完成练习' }}
      </button>
    </view>

    <!-- 答题卡 -->
    <view v-if="cardVisible" class="mask" @click="cardVisible = false">
      <view class="sheet" @click.stop>
        <view class="sheet-head">
          <text class="sheet-title">答题卡</text>
          <text class="muted">已答 {{ Object.keys(session.answers).length }} / {{ ids.length }}</text>
        </view>
        <view class="legend muted">
          <template v-if="mode === Mode.EXAM && !readonly"><text class="dot is-answered" />已答</template>
          <template v-else><text class="dot is-correct" />答对 <text class="dot is-wrong" />答错</template>
          <text class="dot" />未答
        </view>
        <scroll-view scroll-y class="grid-scroll">
          <view class="grid">
            <view v-for="(id, i) in ids" :key="id" class="cell" :class="cardClass(id, i)" @click="goTo(i)">{{ i + 1 }}</view>
          </view>
        </scroll-view>
        <button v-if="!readonly && mode !== Mode.RECITE" class="primary-btn" :disabled="submitting" @click="finish">
          {{ mode === Mode.EXAM ? '交卷' : '结束练习' }}
        </button>
      </view>
    </view>
    <AiSheet
      :session-id="session.id"
      :question-id="aiQid"
      :stem-text="aiQuestion ? htmlText(aiQuestion.stem) : ''"
      :answer-text="aiQuestion?.answer ? answerText(aiQuestion) : ''"
      :options="aiOptions"
      @close="aiQid = null"
    />
    <DraftPad :visible="draftVisible" :question-id="current?.id" @close="draftVisible = false" />
    <NoteSheet :question-id="noteQid" :note="noteQid != null ? questions[noteQid]?.note : null" @close="noteQid = null" @saved="onNoteSheetSaved" />
  </view>
</template>

<!--
  小程序材料框把手的拖动：在视图层直接改框的 max-height，不经过逻辑层、不重新渲染页面，真机上才跟手。
  只能写 ES5（WXS）；return false = 阻止冒泡和页面滚动。
  起点取框「实际显示的高度」，上限取材料本身的高度：存下来的高度比材料还高时，往回拖不会先空拖一段
-->
<script module="materialDrag" lang="wxs">
function num(v, d) {
  var n = parseFloat(v)
  return isNaN(n) ? d : n
}
function start(e, ins) {
  var ds = e.currentTarget.dataset
  var min = num(ds.min, 80)
  var max = num(ds.max, 600)
  var pad = num(ds.pad, 0)
  var h = num(ds.h, min)
  var box = ins.selectComponent('.material')
  var inner = ins.selectComponent('.material-inner')
  if (box && box.getBoundingClientRect) {
    var r = box.getBoundingClientRect()
    if (r && r.height) h = r.height - pad
  }
  if (inner && inner.getBoundingClientRect) {
    var ir = inner.getBoundingClientRect()
    if (ir && ir.height) max = Math.max(min, Math.min(max, ir.height))
  }
  var st = ins.getState()
  st.y = e.touches[0].clientY
  st.h = Math.min(h, max)
  st.min = min
  st.max = max
  return false
}
function move(e, ins) {
  var st = ins.getState()
  if (typeof st.y !== 'number') return false
  var h = Math.round(st.h + e.touches[0].clientY - st.y)
  h = Math.max(st.min, Math.min(st.max, h))
  var box = ins.selectComponent('.material')
  if (box) box.setStyle({ 'max-height': h + 'px' })
  return false
}
module.exports = { start: start, move: move }
</script>

<style lang="scss" scoped>
.practice {
  min-height: 100vh;
  padding-bottom: calc(168rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}
.topbar {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 18rpx 32rpx;
  background: $lemon-surface;
  border-bottom: 1px solid $lemon-line;
  font-size: 25rpx;
}
.mode-tag {
  padding: 4rpx 16rpx;
  border-radius: 10rpx;
  background: $lemon-subtle;
  color: $lemon-muted;
  font-size: 22rpx;
  font-weight: 500;
}
.mode-switch {
  display: flex;
  padding: 4rpx;
  border-radius: 999rpx;
  background: $lemon-subtle;
}
.seg {
  padding: 8rpx 26rpx;
  border-radius: 999rpx;
  font-size: 24rpx;
  font-weight: 500;
  color: $lemon-muted;
}
.seg.on {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.mode-tag.mode-3 {
  background: $lemon-spark-soft;
  color: $lemon-spark-text;
}
.mode-tag.mode-2 {
  background: $lemon-subtle;
  color: $lemon-text;
}
.progress {
  margin-left: auto;
  color: $lemon-text;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.restart {
  color: $lemon-muted-light;
  font-size: 24rpx;
}
.timer {
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: $lemon-text;
}
.timer.urgent {
  color: $lemon-danger;
}
.question-wrap {
  min-height: 60vh;
}
.q-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20rpx;
}
.q-type {
  font-size: 22rpx;
  font-weight: 500;
  color: $lemon-muted;
  background: $lemon-subtle;
  padding: 4rpx 16rpx;
  border-radius: 10rpx;
}
.stem {
  font-size: calc(32rpx * var(--fs, 1));
  line-height: 1.72;
  color: $lemon-text;
  /* 长算式、网址这类中间没空格的长串也要折行，不然超出屏幕被截掉 */
  overflow-wrap: break-word;
  word-break: break-word;
}
/* 材料：铺满卡片顶部（抵掉卡片内边距），浅底当底层；底部多留出被面板压住的那一截，滚到底能看全 */
.material {
  box-sizing: content-box;
  margin: -28rpx -32rpx 0;
  padding: 28rpx 32rpx 60rpx;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  background: $lemon-bg;
  border-radius: $lemon-radius $lemon-radius 0 0;
  font-size: calc(28rpx * var(--fs, 1));
  line-height: 1.7;
  color: $lemon-text;
  overflow-wrap: break-word;
  word-break: break-word;
}
/* 题目面板的上沿：圆角 + 向上的阴影，压住材料底边，看起来题目在材料上面一层 */
.sheet-edge {
  position: relative;
  z-index: 1;
  height: 36rpx;
  margin: -36rpx -32rpx 0;
  background: $lemon-surface;
  border-radius: 36rpx 36rpx 0 0;
  box-shadow: 0 -12rpx 28rpx rgba(0, 0, 0, 0.1);
}
/* 能拖时整条上沿都是热区，把手标签从上沿中间凸出来 */
.sheet-edge.draggable {
  height: 52rpx;
  margin-top: -52rpx;
}
.grip {
  position: absolute;
  left: 50%;
  top: -26rpx;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 10rpx;
  padding: 8rpx 24rpx 4rpx;
  background: $lemon-surface;
  border-radius: 20rpx 20rpx 0 0;
  box-shadow: 0 -8rpx 16rpx rgba(0, 0, 0, 0.08);
  color: $lemon-muted;
}
.grip-arrow {
  font-size: 30rpx;
  line-height: 1;
}
.grip-lines {
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.grip-lines view {
  width: 26rpx;
  height: 3rpx;
  border-radius: 2rpx;
  background: $lemon-muted;
}
.options {
  margin-top: 30rpx;
}
.option {
  display: flex;
  align-items: flex-start;
  gap: 20rpx;
  padding: 24rpx 26rpx;
  margin-bottom: 18rpx;
  border: 2rpx solid transparent;
  background: $lemon-bg;
  border-radius: 22rpx;
  font-size: calc(29rpx * var(--fs, 1));
  line-height: 1.55;
  color: $lemon-text;
}
.option:active {
  opacity: 0.8;
}
.option-content {
  flex: 1;
  min-width: 0;
  overflow-wrap: break-word;
  word-break: break-word;
}
.option-key {
  flex-shrink: 0;
  width: 48rpx;
  height: 48rpx;
  line-height: 48rpx;
  text-align: center;
  border-radius: 50%;
  background: $lemon-surface;
  color: $lemon-text;
  font-weight: 600;
  font-size: 25rpx;
}
.option.is-selected {
  border-color: $lemon-text;
  background: $lemon-subtle;
}
.option.is-selected .option-key {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
/* 能长按排除时：长按不要选中文字、不要弹系统菜单 */
.option.excludable {
  -webkit-user-select: none;
  user-select: none;
  -webkit-touch-callout: none;
}
/* 长按排除的选项变灰 */
.option.is-excluded {
  opacity: 0.35;
}
.option.is-correct {
  border-color: transparent;
  background: $lemon-success-soft;
}
.option.is-correct .option-key {
  background: $lemon-success;
  color: #fff;
}
.option.is-wrong {
  border-color: transparent;
  background: $lemon-danger-soft;
}
.option.is-wrong .option-key {
  background: $lemon-danger;
  color: #fff;
}
.primary-btn {
  margin-top: 18rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  border-radius: 999rpx;
  font-size: 29rpx;
  font-weight: 500;
}
.primary-btn.ghost {
  background: $lemon-subtle;
  color: $lemon-text;
}
.tip {
  margin-top: 24rpx;
  padding: 22rpx 24rpx;
  background: $lemon-bg;
  border-radius: 16rpx;
  color: $lemon-muted;
  font-size: 25rpx;
}
.analysis {
  margin-top: 32rpx;
  padding-top: 28rpx;
  border-top: 1px solid $lemon-line;
  font-size: calc(28rpx * var(--fs, 1));
  line-height: 1.72;
  color: $lemon-text;
  overflow-wrap: break-word;
  word-break: break-word;
}
.answer-line {
  margin-bottom: 12rpx;
  font-size: 27rpx;
}
.right {
  color: $lemon-success;
  font-weight: 600;
}
.wrong {
  color: $lemon-danger;
  font-weight: 600;
}
.gap {
  margin-left: 32rpx;
}
.note-card {
  margin-top: 0;
}
.note-head {
  display: flex;
  align-items: center;
}
.note-title {
  font-weight: 600;
  font-size: calc(28rpx * var(--fs, 1));
  color: $lemon-text;
}
.note-action {
  margin-left: auto;
  color: $lemon-muted;
  font-size: 25rpx;
}
.note-text {
  margin-top: 12rpx;
  font-size: calc(28rpx * var(--fs, 1));
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
.note-imgs {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  margin-top: 12rpx;
}
.note-img {
  width: 160rpx;
  height: 160rpx;
  border-radius: 12rpx;
}
.analysis-head {
  display: flex;
  align-items: center;
  margin: 12rpx 0 8rpx;
}
.analysis-title {
  font-weight: 600;
  color: $lemon-text;
}
.copy-btn {
  margin-left: auto;
  font-size: 24rpx;
  color: $lemon-muted-light;
  padding: 4rpx 0 4rpx 24rpx;
}
/* 「AI解析」：跟在「复制解析」后面；没有「复制解析」时自己靠右 */
.ai-btn {
  display: flex;
  align-items: center;
  gap: 6rpx;
  margin-left: 20rpx;
  padding: 6rpx 18rpx;
  border-radius: 999rpx;
  background: $lemon-spark-soft;
  color: $lemon-spark-text;
  font-size: 24rpx;
  font-weight: 500;
}
.ai-btn.alone {
  margin-left: auto;
}
.ai-spark {
  font-size: 20rpx;
}
.stat-line {
  margin-bottom: 14rpx;
  font-size: 23rpx;
  color: $lemon-muted-light;
  font-variant-numeric: tabular-nums;
}
.self-assess {
  margin-top: 28rpx;
  text-align: center;
}
.self-btns {
  display: flex;
  gap: 20rpx;
  margin-top: 16rpx;
}
.assess-btn {
  flex: 1;
  border-radius: 999rpx;
  font-size: 27rpx;
  font-weight: 500;
}
.assess-btn.right {
  background: $lemon-success-soft;
  color: $lemon-success;
}
.assess-btn.wrong {
  background: $lemon-danger-soft;
  color: $lemon-danger;
}
.assessed {
  margin-top: 16rpx;
}
.loading {
  text-align: center;
  padding: 120rpx 0;
}
.bottombar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  /* 宽屏下与页面内容同宽居中（pages.json maxWidth 750） */
  max-width: 750px;
  margin: 0 auto;
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 18rpx 28rpx calc(18rpx + env(safe-area-inset-bottom));
  background: $lemon-surface;
  border-top: 1px solid $lemon-line;
  box-sizing: border-box;
  z-index: 10;
}
.bar-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4rpx;
  font-size: 20rpx;
  color: $lemon-muted;
  width: 76rpx;
}
.bar-item:active {
  opacity: 0.7;
}
.bar-label {
  line-height: 1.2;
}
.bar-label.fav {
  color: $lemon-spark-text;
}
.nav-btn {
  flex: 1;
  margin: 0;
  font-size: 26rpx;
  font-weight: 500;
  line-height: 76rpx;
  border-radius: 999rpx;
  background: $lemon-subtle;
  color: $lemon-text;
}
.nav-btn.primary {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.42);
  z-index: 20;
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.sheet {
  width: 100%;
  max-width: 750px;
  background: $lemon-surface;
  border-radius: 36rpx 36rpx 0 0;
  padding: 36rpx 32rpx calc(32rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}
.sheet-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}
.sheet-title {
  font-size: 32rpx;
  font-weight: 600;
  color: $lemon-text;
}
.legend {
  display: flex;
  align-items: center;
  gap: 8rpx;
  margin: 16rpx 0 20rpx;
  font-size: 23rpx;
}
.dot {
  display: inline-block;
  width: 16rpx;
  height: 16rpx;
  border-radius: 50%;
  background: $lemon-subtle;
  margin-left: 16rpx;
}
.grid-scroll {
  max-height: 50vh;
}
.grid {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 18rpx;
  padding: 8rpx 0 28rpx;
}
.cell {
  width: 76rpx;
  height: 76rpx;
  line-height: 76rpx;
  margin: 0 auto;
  text-align: center;
  border-radius: 50%;
  background: $lemon-subtle;
  color: $lemon-muted;
  font-size: 26rpx;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.cell.is-current,
.dot.is-current {
  box-shadow: inset 0 0 0 3rpx $lemon-text;
  color: $lemon-text;
}
.is-correct.cell,
.dot.is-correct {
  background: $lemon-success-soft;
  color: $lemon-success;
}
.is-wrong.cell,
.dot.is-wrong {
  background: $lemon-danger-soft;
  color: $lemon-danger;
}
.is-answered.cell,
.dot.is-answered {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.trial-tip {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16rpx;
  margin: 20rpx 32rpx 0;
  padding: 18rpx 24rpx;
  border-radius: 20rpx;
  background: $lemon-surface;
  border-left: 8rpx solid $lemon-spark;
  font-size: 24rpx;
  color: $lemon-text;
}
.trial-link {
  flex-shrink: 0;
  font-weight: 500;
  color: $lemon-spark-text;
}
</style>
