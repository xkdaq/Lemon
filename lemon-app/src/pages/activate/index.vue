<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { activate, type AccessInfo } from '@/api/access'
import { clearAccessCache, loadAccess } from '@/utils/access'
import { isLoggedIn } from '@/utils/auth'
import { showActivation, showPay } from '@/utils/features'
import { goBuy } from '@/utils/pay'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 我的模块：各模块的激活状态；能买的模块显示「购买 / 续费」（小程序）；激活码输入默认收起，点「输入激活码」展开。
 * 从「需要激活」进来（带 moduleId）时直接展开。同一模块没到期再激活 / 续费会顺延。
 */
const info = ref<AccessInfo | null>(null)
const code = ref('')
const loading = ref(false)
/** 从「需要激活」进来时高亮的模块 */
const focusModule = ref(0)
const showCode = ref(false)

onLoad((query) => {
  focusModule.value = Number(query?.moduleId) || 0
  showCode.value = focusModule.value > 0
})

onShow(async () => {
  if (!isLoggedIn()) {
    uni.redirectTo({ url: '/pages/login/index' })
    return
  }
  info.value = await loadAccess(true).catch(() => null)
})

const day = (t: string | null) => (t ? t.slice(0, 10) : '')
const goOrders = () => uni.navigateTo({ url: '/pages/order/list' })

async function submit() {
  const c = code.value.trim()
  if (!c) return uni.showToast({ title: '请输入激活码', icon: 'none' })
  loading.value = true
  try {
    const r = await activate(c)
    code.value = ''
    clearAccessCache()
    info.value = await loadAccess(true).catch(() => info.value)
    // notice：这个小程序没显示该模块（激活照样记在账号上），提示去哪里用，不再引导去刷题
    if (r.notice) {
      uni.showModal({
        title: '激活成功',
        content: `「${r.moduleName}」${r.extended ? '已顺延' : '已激活'}，有效期至 ${day(r.expireAt)}。${r.notice}`,
        showCancel: false,
        confirmText: '知道了',
      })
      return
    }
    uni.showModal({
      title: '激活成功',
      content: `「${r.moduleName}」${r.extended ? '已顺延' : '已激活'}，有效期至 ${day(r.expireAt)}，模块下的所有题库都可以刷了。`,
      showCancel: false,
      confirmText: '去刷题',
      success: () => {
        if (getCurrentPages().length > 1) uni.navigateBack()
        else uni.switchTab({ url: '/pages/index/index' })
      },
    })
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <view v-if="info" class="card list-card">
      <view v-for="m in info.modules" :key="m.moduleId" class="list-row" :class="{ focus: m.moduleId === focusModule && !m.active }">
        <view class="grow">{{ m.name }}</view>
        <text v-if="m.free" class="state on">免费</text>
        <text v-else-if="m.active" class="state on">已激活 · 至 {{ day(m.expireAt) }}</text>
        <text v-else-if="m.expireAt" class="state">已过期（{{ day(m.expireAt) }}）</text>
        <text v-else class="state">{{ showActivation ? '未激活' : '未开通' }}</text>
        <view v-if="showPay && m.buyable && !m.free" class="btn btn-small" :class="m.active ? 'btn-ghost' : 'btn-primary'" @click="goBuy(m.moduleId)">
          {{ m.active ? '续费' : '购买' }}
        </view>
      </view>
    </view>
    <view v-if="info && info.trialQuestions > 0" class="muted foot">
      未激活的模块可以浏览全部题库，每个章节免费试做前 {{ info.trialQuestions }} 题。
    </view>
    <view class="code-link" @click="goOrders">我的订单 ›</view>

    <!-- 小程序可由后台开关隐藏激活码入口 -->
    <view v-if="showActivation && showCode" class="card">
      <view class="title">输入激活码</view>
      <view class="muted sub">一个激活码对应一个模块，激活后该模块下的所有题库都可以刷。</view>
      <view class="field">
        <input v-model="code" maxlength="40" placeholder="如 ABCD-EFGH-JKMN" class="code-input" @confirm="submit" />
      </view>
      <button class="submit" :loading="loading" :disabled="loading" @click="submit">激活</button>
    </view>

    <view v-else-if="showActivation" class="code-link" @click="showCode = true">输入激活码 ›</view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}
.title {
  font-size: 32rpx;
  font-weight: 600;
}
.sub {
  margin: 8rpx 0 28rpx;
  font-size: 24rpx;
}
.field {
  background: $lemon-bg;
  border-radius: 20rpx;
  padding: 24rpx 28rpx;
}
.code-input {
  font-size: 32rpx;
  letter-spacing: 2rpx;
}
.submit {
  margin-top: 32rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  border-radius: 999rpx;
  font-size: 29rpx;
  font-weight: 500;
}
.grow {
  flex: 1;
}
.state {
  font-size: 25rpx;
  color: $lemon-muted-light;
}
.state.on {
  color: $lemon-spark-text;
  font-weight: 500;
}
.focus {
  background: $lemon-spark-soft;
  margin: 0 -32rpx;
  padding-left: 32rpx;
  padding-right: 32rpx;
}
.code-link {
  padding: 28rpx 34rpx;
  font-size: 26rpx;
  color: $lemon-muted;
}
.foot {
  padding: 8rpx 32rpx;
  font-size: 24rpx;
}
</style>
