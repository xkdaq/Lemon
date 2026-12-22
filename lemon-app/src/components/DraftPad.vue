<script setup lang="ts">
import { getCurrentInstance, nextTick, onBeforeUnmount, reactive, watch } from 'vue'

/**
 * 草稿纸：做题页上盖一层透明画板，手指直接在题目上圈画、演算。
 * - 每道题各一张，关掉再打开还在；只存在内存里，离开做题页就没了
 * - 笔迹按页面坐标记（加上打开时页面的滚动距离），页面滚到别处再打开，笔迹跟着题目内容对齐
 * - 撤销 / 重做 / 清空（清空也能撤销）
 * 画板打开时盖住整个页面和底部栏，页面不能滚动、点不到题目；关掉才能作答、翻题。
 */
const props = defineProps<{ visible: boolean; questionId?: number }>()
const emit = defineEmits<{ close: [] }>()

const COLOR = '#f97316'
const LINE_WIDTH = 3
/** 两点离得太近不记，减少点数 */
const MIN_STEP = 1.5

/** 点的 y 是页面坐标：画布坐标 + 打开时页面的滚动距离 */
type Point = { x: number; y: number }
type Stroke = Point[]
type Op = { add: Stroke } | { clear: Stroke[] }
interface Pad {
  strokes: Stroke[]
  undo: Op[]
  redo: Op[]
}

const pads = new Map<number, Pad>()
const state = reactive({ canUndo: false, canRedo: false, empty: true })

const instance = getCurrentInstance()
let ctx: any = null
let width = 0
let height = 0
let rectLeft = 0
let rectTop = 0
/** 这次打开时页面的滚动距离 */
let scrollY = 0
let current: Stroke | null = null
/** 解绑网页端的鼠标事件（只有 H5 绑过） */
let unbindMouse = () => {}
/** 每次打开加一：快速关了又开时，上一次还没跑完的初始化作废 */
let openSeq = 0

function pad(): Pad | null {
  const id = props.questionId
  if (id == null) return null
  let p = pads.get(id)
  if (!p) {
    p = { strokes: [], undo: [], redo: [] }
    pads.set(id, p)
  }
  return p
}

function sync() {
  const p = pad()
  state.canUndo = !!p?.undo.length
  state.canRedo = !!p?.redo.length
  state.empty = !p?.strokes.length
}

watch(
  () => props.visible,
  (v) => {
    current = null
    ctx = null
    openSeq++
    unbindMouse()
    if (v) open()
  },
)
onBeforeUnmount(() => unbindMouse())

async function open() {
  const seq = openSeq
  sync()
  const top = await pageScrollTop()
  await nextTick()
  const res = await canvasInfo()
  if (!res || seq !== openSeq) return
  scrollY = top
  const node = res.node
  width = res.width
  height = res.height
  rectLeft = res.left ?? 0
  rectTop = res.top ?? 0
  // #ifdef H5
  // uni 的 H5 canvas 已经按设备像素比设好画布大小，并改写了 lineTo、stroke 等方法自动乘像素比，直接按 CSS 像素画
  ctx = node.getContext('2d')
  // #endif
  // #ifndef H5
  const dpr = (uni.getWindowInfo?.() ?? uni.getSystemInfoSync()).pixelRatio || 2
  node.width = Math.round(width * dpr)
  node.height = Math.round(height * dpr)
  ctx = node.getContext('2d')
  ctx.scale(dpr, dpr)
  // #endif
  bindMouse(node)
  redraw()
}

function pageScrollTop(): Promise<number> {
  return new Promise((resolve) => {
    uni.createSelectorQuery().selectViewport().scrollOffset((r: any) => resolve(r?.scrollTop ?? 0)).exec()
  })
}

/** 画布刚渲染出来时可能还查不到节点，重试几次 */
async function canvasInfo(): Promise<any> {
  for (let i = 0; i < 6; i++) {
    const res = await new Promise<any>((resolve) => {
      uni.createSelectorQuery().in(instance?.proxy).select('#draft-canvas')
        .fields({ node: true, size: true, rect: true } as any, () => {})
        .exec((r: any[]) => resolve(r?.[0]))
    })
    if (res?.node && res.width > 0) return res
    if (!props.visible) return null
    await new Promise((r) => setTimeout(r, 50))
  }
  return null
}

// ==================== 绘制 ====================

function setPen() {
  ctx.strokeStyle = COLOR
  ctx.fillStyle = COLOR
  ctx.lineWidth = LINE_WIDTH
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
}

const mid = (a: Point, b: Point) => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 })

function dot(p: Point) {
  ctx.beginPath()
  ctx.arc(p.x, p.y - scrollY, LINE_WIDTH / 2, 0, Math.PI * 2)
  ctx.fill()
}

/** 整条笔画：起点 → 第一段中点走直线，之后每个点当控制点、相邻中点当端点画二次曲线，最后接到终点（和边画边描的算法一致） */
function drawStroke(s: Stroke) {
  if (s.length === 1) return dot(s[0])
  const y = (p: Point) => p.y - scrollY
  ctx.beginPath()
  ctx.moveTo(s[0].x, y(s[0]))
  const m0 = mid(s[0], s[1])
  ctx.lineTo(m0.x, y(m0))
  for (let i = 1; i < s.length - 1; i++) {
    const m = mid(s[i], s[i + 1])
    ctx.quadraticCurveTo(s[i].x, y(s[i]), m.x, y(m))
  }
  const last = s[s.length - 1]
  ctx.lineTo(last.x, y(last))
  ctx.stroke()
}

function redraw() {
  if (!ctx) return
  ctx.clearRect(0, 0, width, height)
  setPen()
  pad()?.strokes.forEach(drawStroke)
}

// ==================== 手势 ====================

function pointOf(e: any): Point | null {
  const t = e.touches?.[0] ?? e.changedTouches?.[0]
  if (!t) return null
  // 画布的触摸点带 x / y（相对画布）；没有时按屏幕坐标换算
  const x = typeof t.x === 'number' ? t.x : t.clientX - rectLeft
  const y = typeof t.y === 'number' ? t.y : t.clientY - rectTop
  return { x, y: y + scrollY }
}

function onTouchStart(e: any) {
  // 两指以上不画（多半是误触）
  if ((e.touches?.length ?? 1) > 1) return
  const p = pointOf(e)
  if (p) begin(p)
}

function onTouchMove(e: any) {
  const p = pointOf(e)
  if (p) extend(p)
}

function begin(p: Point) {
  if (!ctx) return
  current = [p]
  setPen()
}

function extend(p: Point) {
  if (!ctx || !current) return
  const s = current
  const prev = s[s.length - 1]
  if (Math.abs(p.x - prev.x) < MIN_STEP && Math.abs(p.y - prev.y) < MIN_STEP) return
  s.push(p)
  // 边画边描：只补最新的一小段
  const y = (q: Point) => q.y - scrollY
  ctx.beginPath()
  if (s.length === 2) {
    const m = mid(s[0], s[1])
    ctx.moveTo(s[0].x, y(s[0]))
    ctx.lineTo(m.x, y(m))
  } else {
    const a = mid(s[s.length - 3], s[s.length - 2])
    const b = mid(s[s.length - 2], p)
    ctx.moveTo(a.x, y(a))
    ctx.quadraticCurveTo(s[s.length - 2].x, y(s[s.length - 2]), b.x, y(b))
  }
  ctx.stroke()
}

function finish() {
  const s = current
  current = null
  const p = pad()
  if (!ctx || !s || !p) return
  if (s.length === 1) {
    dot(s[0])
  } else {
    const a = mid(s[s.length - 2], s[s.length - 1])
    const last = s[s.length - 1]
    ctx.beginPath()
    ctx.moveTo(a.x, a.y - scrollY)
    ctx.lineTo(last.x, last.y - scrollY)
    ctx.stroke()
  }
  p.strokes.push(s)
  p.undo.push({ add: s })
  p.redo = []
  sync()
}

/** 网页端电脑上用鼠标画（按住左键拖），松开在画布外也算结束 */
function bindMouse(node: any) {
  // #ifdef H5
  const at = (e: MouseEvent): Point => {
    const r = node.getBoundingClientRect()
    return { x: e.clientX - r.left, y: e.clientY - r.top + scrollY }
  }
  const down = (e: MouseEvent) => e.button === 0 && begin(at(e))
  const move = (e: MouseEvent) => current && extend(at(e))
  const up = () => current && finish()
  // 真正的 <canvas> 上面还盖着 uni-canvas 放插槽的一层 div，鼠标事件要绑在外面的 uni-canvas 上
  const el: HTMLElement = node.parentElement ?? node
  el.addEventListener('mousedown', down)
  window.addEventListener('mousemove', move)
  window.addEventListener('mouseup', up)
  unbindMouse = () => {
    el.removeEventListener('mousedown', down)
    window.removeEventListener('mousemove', move)
    window.removeEventListener('mouseup', up)
    unbindMouse = () => {}
  }
  // #endif
}

// ==================== 工具栏 ====================

function undo() {
  const p = pad()
  const op = p?.undo.pop()
  if (!p || !op) return
  if ('add' in op) p.strokes.pop()
  else p.strokes = op.clear
  p.redo.push(op)
  sync()
  redraw()
}

function redo() {
  const p = pad()
  const op = p?.redo.pop()
  if (!p || !op) return
  if ('add' in op) p.strokes.push(op.add)
  else p.strokes = []
  p.undo.push(op)
  sync()
  redraw()
}

function clear() {
  const p = pad()
  if (!p || !p.strokes.length) return
  p.undo.push({ clear: p.strokes })
  p.strokes = []
  p.redo = []
  sync()
  redraw()
}
</script>

<template>
  <view v-if="visible" class="draft" @touchmove.stop.prevent>
    <view class="board">
      <canvas
        id="draft-canvas"
        type="2d"
        class="draft-canvas"
        disable-scroll
        @touchstart="onTouchStart"
        @touchmove="onTouchMove"
        @touchend="finish"
        @touchcancel="finish"
      />
      <view v-if="state.empty" class="hint">草稿纸：直接在题目上写写画画</view>
    </view>
    <view class="toolbar">
      <view class="tool" @click="emit('close')">
        <view class="ic ic-close" />
        <text class="tool-label">关闭</text>
      </view>
      <view class="tool" :class="{ off: !state.canUndo }" @click="undo">
        <view class="ic ic-undo" />
        <text class="tool-label">撤销</text>
      </view>
      <view class="tool" :class="{ off: !state.canRedo }" @click="redo">
        <view class="ic ic-redo" />
        <text class="tool-label">重做</text>
      </view>
      <view class="tool" :class="{ off: state.empty }" @click="clear">
        <view class="ic ic-trash" />
        <text class="tool-label">清空</text>
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
$bar-height: 112rpx;

/* 盖住整个页面（H5 留出 uni 的标题栏，小程序没有 --window-top 取 0），浅灰罩一层表示在草稿状态 */
.draft {
  position: fixed;
  top: var(--window-top, 0px);
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 30;
  background: rgba(120, 120, 120, 0.16);
}
.board {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: calc(#{$bar-height} + env(safe-area-inset-bottom));
}
.draft-canvas {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
}
.hint {
  position: absolute;
  top: 24rpx;
  left: 50%;
  transform: translateX(-50%);
  padding: 10rpx 24rpx;
  border-radius: 999rpx;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 23rpx;
  white-space: nowrap;
  pointer-events: none;
}
.toolbar {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  /* 宽屏下与页面内容同宽居中（pages.json maxWidth 750） */
  max-width: 750px;
  margin: 0 auto;
  height: calc(#{$bar-height} + env(safe-area-inset-bottom));
  padding-bottom: env(safe-area-inset-bottom);
  display: flex;
  align-items: center;
  background: $lemon-surface;
  border-top: 1px solid $lemon-line;
  box-sizing: border-box;
}
.tool {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4rpx;
  color: $lemon-text;
}
.tool .ic {
  width: 40rpx;
  height: 40rpx;
  background-color: $lemon-text;
}
.tool:active {
  opacity: 0.6;
}
.tool.off {
  opacity: 0.3;
}
.tool-label {
  font-size: 20rpx;
  line-height: 1.2;
}
</style>
