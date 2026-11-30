<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { applyRefund, cancelRefund, getOrder, validityText, yuan, type Order } from '@/api/pay'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/** 订单详情：开通情况、退款申请 / 进度。待支付的单打开时向微信查一次 */
const orderNo = ref('')
const order = ref<Order | null>(null)
const showForm = ref(false)
const reason = ref('')
const submitting = ref(false)

onLoad((query) => {
  orderNo.value = String(query?.orderNo ?? '')
})

async function load(sync = false) {
  if (!orderNo.value) return
  order.value = await getOrder(orderNo.value, sync).catch(() => order.value)
}
onShow(() => load(true))

const day = (t: string | null) => (t ? t.slice(0, 10) : '')
const REFUND_STATUS: Record<number, string> = { 0: '审核中', 1: '退款中', 2: '已退款', 3: '未通过', 4: '退款失败' }
const refundTitle = computed(() => {
  const r = order.value?.refund
  if (!r) return ''
  return r.source === 3 ? `Apple 退款 · ${REFUND_STATUS[r.status] ?? ''}` : `退款${REFUND_STATUS[r.status] ?? ''}`
})

async function submit() {
  const text = reason.value.trim()
  if (!text) return uni.showToast({ title: '请填写退款原因', icon: 'none' })
  submitting.value = true
  try {
    await applyRefund(orderNo.value, text)
    showForm.value = false
    reason.value = ''
    uni.showToast({ title: '已提交，请等待处理', icon: 'none' })
    load()
  } finally {
    submitting.value = false
  }
}

function cancel() {
  uni.showModal({
    title: '撤销退款申请',
    content: '确定撤销吗？撤销后在期限内还可以重新申请。',
    success: async (r) => {
      if (!r.confirm) return
      await cancelRefund(orderNo.value)
      uni.showToast({ title: '已撤销', icon: 'none' })
      load()
    },
  })
}

const goService = () => uni.navigateTo({ url: '/pages/service/index' })
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view v-if="order" class="page">
    <view class="hero">
      <view class="hero-label">{{ order.statusText }}</view>
      <view class="hero-num">¥{{ yuan(order.paidAmount ?? order.amount) }}</view>
      <view v-if="order.refundAmount > 0" class="hero-sub">已退款 ¥{{ yuan(order.refundAmount) }}</view>
      <view v-else-if="order.status === 1 && order.accessAfter" class="hero-sub">「{{ order.moduleName }}」有效期至 {{ day(order.accessAfter) }}</view>
      <view v-else-if="order.status === 0" class="hero-sub">还没有收到支付结果；如果已付款，几分钟内会自动开通</view>
    </view>

    <view class="card list-card">
      <view class="list-row"><text class="k muted">模块</text><text class="v">{{ order.moduleName }}</text></view>
      <view class="list-row"><text class="k muted">套餐</text><text class="v">{{ order.planName }}（{{ validityText(order) }}）</text></view>
      <view class="list-row"><text class="k muted">订单号</text><text class="v mono">{{ order.orderNo }}</text></view>
      <view class="list-row"><text class="k muted">下单时间</text><text class="v">{{ order.createdAt }}</text></view>
      <view v-if="order.paidAt" class="list-row"><text class="k muted">支付时间</text><text class="v">{{ order.paidAt }}</text></view>
      <view v-if="order.paidAt" class="list-row"><text class="k muted">支付方式</text><text class="v">{{ order.apple ? 'Apple 支付' : '微信支付' }}</text></view>
    </view>

    <view v-if="order.refund" class="card">
      <view class="refund-title">{{ refundTitle }}</view>
      <view class="muted line">申请时间 {{ order.refund.createdAt }} · ¥{{ yuan(order.refund.amount) }}</view>
      <view v-if="order.refund.reason && order.refund.source === 1" class="muted line">原因：{{ order.refund.reason }}</view>
      <view v-if="order.refund.status === 3 && order.refund.rejectReason" class="line danger">未通过：{{ order.refund.rejectReason }}</view>
      <view v-if="order.refund.status === 4" class="line danger">退款失败，请联系客服处理</view>
      <view v-if="order.refund.status === 2" class="muted line">已原路退回，退款时间 {{ order.refund.refundedAt }}</view>
      <view v-if="order.refund.status === 1" class="muted line">正在原路退回，一般几分钟内到账</view>
      <view v-if="order.refund.status === 0" class="actions">
        <view class="btn btn-small" @click="cancel">撤销申请</view>
      </view>
    </view>

    <!-- 申请退款 -->
    <view v-if="order.canRefund" class="card">
      <template v-if="showForm">
        <view class="refund-title">申请退款</view>
        <view class="muted line">退款金额 ¥{{ yuan((order.paidAmount ?? order.amount) - order.refundAmount) }}，审核通过后原路退回，并收回这笔订单开通的有效期。</view>
        <textarea v-model="reason" class="reason" maxlength="200" placeholder="请填写退款原因" :auto-height="true" />
        <view class="actions">
          <view class="btn btn-small" @click="showForm = false">取消</view>
          <button class="btn btn-primary btn-small submit" :loading="submitting" :disabled="submitting" @click="submit">提交申请</button>
        </view>
      </template>
      <view v-else class="refund-entry" @click="showForm = true">
        <text>申请退款</text>
        <text class="muted small">{{ order.refundDeadline ? `${day(order.refundDeadline)} 前可申请` : '' }} ›</text>
      </view>
    </view>
    <view v-else-if="order.status === 1 && order.refundHint && !order.refund" class="muted hint">{{ order.refundHint }}</view>

    <view class="service muted" @click="goService">订单有问题？联系客服 ›</view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}
.k {
  width: 140rpx;
  flex-shrink: 0;
}
.v {
  flex: 1;
  text-align: right;
  font-size: 28rpx;
  word-break: break-all;
}
.mono {
  font-family: ui-monospace, Menlo, monospace;
  font-size: 24rpx;
}
.refund-title {
  font-size: 30rpx;
  font-weight: 600;
}
.line {
  margin-top: 10rpx;
  font-size: 26rpx;
  line-height: 1.6;
}
.danger {
  color: $lemon-danger;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 16rpx;
  margin-top: 20rpx;
}
.submit {
  margin: 0;
  line-height: 1.4;
}
.reason {
  width: 100%;
  box-sizing: border-box;
  min-height: 160rpx;
  margin-top: 20rpx;
  padding: 20rpx;
  border: 1px solid $lemon-line;
  border-radius: 16rpx;
  background: $lemon-bg;
  font-size: 28rpx;
}
.refund-entry {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 30rpx;
}
.small {
  font-size: 24rpx;
}
.hint {
  padding: 8rpx 32rpx;
  font-size: 24rpx;
}
.service {
  padding: 32rpx;
  text-align: center;
  font-size: 26rpx;
}
</style>
