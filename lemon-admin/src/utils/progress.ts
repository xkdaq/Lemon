import { reactive } from 'vue'

/**
 * 顶部加载进度条：切换页面（加载页面代码）和请求接口时显示，让每次点击都有即时反馈。
 * 多个任务同时进行时用计数，全部结束才走完；很快完成（150ms 内）的不显示，避免闪一下。
 */
export const progress = reactive({ visible: false, percent: 0 })

let pending = 0
let showTimer: ReturnType<typeof setTimeout> | undefined
let trickleTimer: ReturnType<typeof setInterval> | undefined
let hideTimer: ReturnType<typeof setTimeout> | undefined

function trickle() {
  // 越接近 90% 走得越慢，任务结束前不会走满
  progress.percent += (90 - progress.percent) * 0.08
}

export function startProgress() {
  pending++
  if (pending > 1 || showTimer || progress.visible) return
  clearTimeout(hideTimer)
  showTimer = setTimeout(() => {
    showTimer = undefined
    progress.percent = 8
    progress.visible = true
    trickleTimer = setInterval(trickle, 200)
  }, 150)
}

export function doneProgress() {
  if (pending === 0) return
  pending--
  if (pending > 0) return
  clearTimeout(showTimer)
  showTimer = undefined
  if (!progress.visible) return
  clearInterval(trickleTimer)
  progress.percent = 100
  hideTimer = setTimeout(() => {
    progress.visible = false
    progress.percent = 0
  }, 250)
}
