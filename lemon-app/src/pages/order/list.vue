<script setup lang="ts">
import { ref } from 'vue'
import { onPullDownRefresh, onReachBottom, onShow } from '@dcloudio/uni-app'
import { listOrders, yuan, type Order } from '@/api/pay'
import { isLoggedIn } from '@/utils/auth'
import { usePageTheme } from '@/utils/settings'
import EmptyState from '@/components/EmptyState.vue'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/** 我的订单：最近的在前（不含没付款就关闭的单） */
const list = ref<Order[]>([])
const total = ref(0)
const loading = ref(false)
const loaded = ref(false)
let pageNum = 0

async function loadMore(reset = false) {
  if (loading.value) return
  if (!reset && loaded.value && list.value.length >= total.value) return
  loading.value = true
  try {
    const r = await listOrders(reset ? 1 : pageNum + 1)
    pageNum = reset ? 1 : pageNum + 1
    list.value = reset ? r.list : list.value.concat(r.list)
    total.value = r.total
    loaded.value = true
  } finally {
    loading.value = false
  }
}

onShow(() => {
  if (!isLoggedIn()) {
    uni.redirectTo({ url: '/pages/login/index' })
    return
  }
  loadMore(true)
})
onPullDownRefresh(() => loadMore(true).finally(() => uni.stopPullDownRefresh()))
onReachBottom(() => loadMore())

const open = (o: Order) => uni.navigateTo({ url: `/pages/order/detail?orderNo=${o.orderNo}` })
const stateClass = (o: Order) =>
  o.status === 1 && o.statusText === '已支付' ? 'ok' : o.status === 4 || o.status === 3 ? 'refund' : o.statusText === '退款审核中' ? 'wait' : ''
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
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
    <EmptyState
      v-if="loaded && !list.length"
      icon="order"
      title="还没有订单"
      desc="开通模块后的购买记录会显示在这里"
    />
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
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
