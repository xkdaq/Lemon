/**
 * 底部弹框打开时锁住后面的页面，防止滑动弹框时底下的题目跟着滚（滚动穿透）。
 * 只在 H5 需要：小程序里弹框遮罩的 @touchmove.stop 会编译成 catchtouchmove，本来就不会穿透。
 * iOS 上给 body 设 overflow:hidden 不一定管用，所以用 position:fixed 把 body 冻住，关闭时再滚回原来的位置。
 * 多个弹框叠着开时按次数计数，最后一个关掉才解锁。
 */
let locks = 0
let savedY = 0

export function lockPageScroll() {
  // #ifdef H5
  if (locks++ > 0) return
  savedY = window.scrollY || document.documentElement.scrollTop || 0
  const s = document.body.style
  s.position = 'fixed'
  s.top = `-${savedY}px`
  s.left = '0'
  s.right = '0'
  s.width = '100%'
  // #endif
}

export function unlockPageScroll() {
  // #ifdef H5
  if (locks === 0 || --locks > 0) return
  const s = document.body.style
  s.position = ''
  s.top = ''
  s.left = ''
  s.right = ''
  s.width = ''
  window.scrollTo(0, savedY)
  // #endif
}
