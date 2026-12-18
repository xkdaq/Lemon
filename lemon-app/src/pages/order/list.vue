<script setup lang="ts">
import { computed, ref } from 'vue'
import { onPullDownRefresh, onReachBottom, onShow } from '@dcloudio/uni-app'
import { listOrders, yuan, type Order, type OrderTab } from '@/api/pay'
import { isLoggedIn } from '@/utils/auth'
import { usePageTheme } from '@/utils/settings'
import EmptyState from '@/components/EmptyState.vue'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/** 我的订单：按类型分标签，最近的在前（没付款就取消的单不显示） */
const TABS: { key: OrderTab; name: string; empty: string }[] = [
  { key: 'all', name: '全部', empty: '开通模块后的购买记录会显示在这里' },
  { key: 'pending', name: '待支付', empty: '没有待支付的订单；10 分钟内没付款的订单会自动取消' },
  { key: 'paid', name: '已支付', empty: '还没有已支付的订单' },
  { key: 'refund', name: '退款', empty: '没有退款的订单' },
]
const tab = ref<OrderTab>('all')
const list = ref<Order[]>([])
const total = ref(0)
const loading = ref(false)
const loaded = ref(false)
let pageNum = 0
/** 每次重新加载加一，切换标签时丢掉上一个标签还没回来的结果 */
let seq = 0

const hasMore = computed(() => loaded.value && list.value.length < total.value)
const emptyDesc = computed(() => TABS.find((t) => t.key === tab.value)?.empty ?? '')

async function load(reset = false) {
  if (!reset && (loading.value || !hasMore.value)) return
  const my = ++seq
  const page = reset ? 1 : pageNum + 1
  loading.value = true
  try {
    const r = await listOrders(page, tab.value)
    if (my !== seq) return
    pageNum = page
    // 翻页期间有新单或有单被取消时，按订单号去重，不重复显示
    list.value = reset ? r.list : list.value.concat(r.list.filter((o) => !list.value.some((x) => x.orderNo === o.orderNo)))
    total.value = r.total
    loaded.value = true
  } finally {
    if (my === seq) loading.value = false
  }
}

function switchTab(key: OrderTab) {
  if (key === tab.value) return
  tab.value = key
  list.value = []
  total.value = 0
  loaded.value = false
  load(true)
}

onShow(() => {
  if (!isLoggedIn()) {
    uni.redirectTo({ url: '/pages/login/index' })
    return
  }
  load(true)
})
onPullDownRefresh(() => load(true).finally(() => uni.stopPullDownRefresh()))
onReachBottom(() => load())

const open = (o: Order) => uni.navigateTo({ url: `/pages/order/detail?orderNo=${o.orderNo}` })
const stateClass = (o: Order) =>
  o.status === 1 && o.statusText === '已支付' ? 'ok' : o.status === 4 || o.status === 3 ? 'refund' : o.statusText === '退款审核中' || o.status === 0 ? 'wait' : ''
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <view class="tabs">
      <view v-for="t in TABS" :key="t.key" class="tab" :class="{ on: tab === t.key }" @click="switchTab(t.key)">{{ t.name }}</view>
    </view>
    <view v-for="o in list" :key="o.orderNo" class="card item" @click="open(o)">
      <view class="top">
        <text class="name">{{ o.moduleName }} · {{ o.planName }}</text>
        <text class="state" :class="stateClass(o)">{{ o.statusText }}</text>
      </view>
      <view class="bottom muted">
        <text>{{ o.paidAt ?? o.createdAt }}</text>
        <text class="amount">¥{{ yuan(o.paidAmount ?? o.amount) }}</text>
      </view>
    </view>
    <EmptyState v-if="loaded && !list.length" icon="order" :title="tab === 'all' ? '还没有订单' : '没有订单'" :desc="emptyDesc" />
    <view v-else-if="loading && list.length" class="end muted">加载中…</view>
    <view v-else-if="hasMore" class="end muted more" @click="load()">上拉或点这里加载更多</view>
    <view v-else-if="loaded && list.length" class="end muted">没有更多了</view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}
.tabs {
  display: flex;
  gap: 14rpx;
  padding: 24rpx 32rpx 8rpx;
}
.tab {
  padding: 10rpx 26rpx;
  border-radius: 999rpx;
  background: $lemon-surface;
  color: $lemon-muted;
  font-size: 25rpx;
  font-weight: 500;
}
.tab.on {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.end {
  text-align: center;
  padding: 40rpx 0 8rpx;
  font-size: 24rpx;
}
.more {
  color: $lemon-primary;
}
.top,
.bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
}
.name {
  font-size: 30rpx;
  font-weight: 600;
  flex: 1;
  min-width: 0;
}
.state {
  font-size: 24rpx;
  color: $lemon-muted;
  flex-shrink: 0;
}
.state.ok {
  color: $lemon-success;
}
.state.wait {
  color: $lemon-warning;
}
.state.refund {
  color: $lemon-danger;
}
.bottom {
  margin-top: 12rpx;
  font-size: 24rpx;
}
.amount {
  font-size: 30rpx;
  color: $lemon-text;
  font-weight: 600;
}
.empty {
  padding: 120rpx 0;
  text-align: center;
}
</style>
