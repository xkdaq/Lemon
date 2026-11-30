<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import brand from '@/brand.json'
import { getPlans, validityText, yuan, type ModulePlans, type Plan } from '@/api/pay'
import { openDocument } from '@/api/site'
import { loadAccess } from '@/utils/access'
import { isLoggedIn } from '@/utils/auth'
import { showActivation, showPay } from '@/utils/features'
import { isIos, payUnsupportedReason, purchase } from '@/utils/pay'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 购买模块：选择套餐 → 勾选购买须知 → 微信虚拟支付。没带 moduleId 时先选模块（只列能买的）。
 * 网页端不能购买（虚拟支付只能在小程序里用），提示去小程序；有激活码的可以去激活。
 */
const moduleId = ref(0)
const modules = ref<{ moduleId: number; name: string; active: boolean; expireAt: string | null }[]>([])
const data = ref<ModulePlans | null>(null)
const selected = ref(0)
const agreed = ref(false)
const paying = ref(false)
const loaded = ref(false)
const unsupported = payUnsupportedReason()
const ios = isIos()

onLoad((query) => {
  moduleId.value = Number(query?.moduleId) || 0
})

onShow(async () => {
  if (!isLoggedIn()) {
    uni.redirectTo({ url: '/pages/login/index' })
    return
  }
  const access = await loadAccess(true).catch(() => null)
  modules.value = (access?.modules ?? []).filter((m) => m.buyable)
  if (!moduleId.value && modules.value.length) moduleId.value = modules.value[0].moduleId
  await load()
  loaded.value = true
})

async function load() {
  if (!moduleId.value) return
  data.value = await getPlans(moduleId.value).catch(() => null)
  const first = data.value?.plans.find((p) => p.available)
  if (!data.value?.plans.some((p) => p.id === selected.value && p.available)) selected.value = first?.id ?? 0
  if (data.value) uni.setNavigationBarTitle({ title: `开通「${data.value.moduleName}」` })
}

function pickModule(id: number) {
  if (id === moduleId.value) return
  moduleId.value = id
  selected.value = 0
  load()
}

const plan = computed<Plan | undefined>(() => data.value?.plans.find((p) => p.id === selected.value))
const day = (t: string | null) => (t ? t.slice(0, 10) : '')

function pick(p: Plan) {
  if (!p.available) {
    uni.showToast({ title: p.reason || '该套餐暂不能购买', icon: 'none' })
    return
  }
  selected.value = p.id
}

async function buy() {
  const p = plan.value
  if (!p || paying.value) return
  if (unsupported) return uni.showModal({ title: '暂时不能购买', content: unsupported, showCancel: false })
  if (!agreed.value) return uni.showToast({ title: '请先阅读并同意《购买须知》', icon: 'none' })
  paying.value = true
  try {
    const r = await purchase(p)
    if (r.result === 'cancel') {
      uni.showToast({ title: '已取消支付', icon: 'none' })
      return
    }
    if (r.result === 'paid' && r.order) {
      uni.showModal({
        title: '购买成功',
        content: `「${r.order.moduleName}」已开通，有效期至 ${day(r.order.accessAfter)}，模块下的所有题库都可以刷了。`,
        showCancel: false,
        confirmText: '去刷题',
        success: () => {
          if (getCurrentPages().length > 1) uni.navigateBack()
          else uni.switchTab({ url: '/pages/index/index' })
        },
      })
      return
    }
    uni.showModal({
      title: '支付结果确认中',
      content: '如果已经付款，几分钟内会自动开通，可以在「我的 → 我的订单」查看。',
      showCancel: false,
      confirmText: '查看订单',
      success: () => uni.redirectTo({ url: r.orderNo ? `/pages/order/detail?orderNo=${r.orderNo}` : '/pages/order/list' }),
    })
  } catch (e) {
    const msg = e instanceof Error ? e.message : '购买失败，请稍后再试'
    uni.showModal({ title: '购买失败', content: msg, showCancel: false })
  } finally {
    paying.value = false
    load()
  }
}

const goActivate = () => uni.redirectTo({ url: `/pages/activate/index${moduleId.value ? `?moduleId=${moduleId.value}` : ''}` })
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <!-- 网页端（或后台关了购买）：不能在这里买 -->
    <view v-if="!showPay" class="card empty-card">
      <view class="title">请在微信小程序里购买</view>
      <view class="muted sub">在微信里搜索「{{ brand.name }}」小程序，登录同一个账号后，在「我的 → 我的模块」购买。</view>
      <view v-if="showActivation" class="link" @click="goActivate">有激活码？去激活 ›</view>
    </view>

    <template v-else-if="loaded">
      <view v-if="modules.length > 1" class="tabs">
        <view v-for="m in modules" :key="m.moduleId" class="tab" :class="{ on: m.moduleId === moduleId }" @click="pickModule(m.moduleId)">{{ m.name }}</view>
      </view>

      <view v-if="data" class="card head">
        <view class="name">{{ data.moduleName }}</view>
        <view class="muted">
          {{ data.active && data.currentExpire ? `有效期至 ${day(data.currentExpire)}，续费会在此基础上顺延` : data.currentExpire ? `已于 ${day(data.currentExpire)} 到期` : '开通后可刷该模块下的全部题库' }}
        </view>
      </view>

      <view v-if="data && data.plans.length" class="plans">
        <view v-for="p in data.plans" :key="p.id" class="card plan" :class="{ on: p.id === selected, off: !p.available }" @click="pick(p)">
          <view class="plan-main">
            <view class="plan-name">{{ p.name }}</view>
            <view class="muted plan-sub">{{ p.available ? `${validityText(p)} · 购买后有效期至 ${day(p.expireAfterBuy)}` : p.reason }}</view>
          </view>
          <view class="price"><text class="yen">¥</text>{{ yuan(p.price) }}</view>
        </view>
      </view>
      <view v-else class="card empty-card">
        <view class="title">暂不支持购买</view>
        <view class="muted sub">{{ modules.length ? '这个模块暂时没有可购买的套餐。' : '目前没有可以购买的模块。' }}</view>
        <view v-if="showActivation" class="link" @click="goActivate">有激活码？去激活 ›</view>
      </view>

      <template v-if="data && data.plans.length">
        <view class="agree" @click="agreed = !agreed">
          <view class="check" :class="{ on: agreed }">{{ agreed ? '✓' : '' }}</view>
          <text class="muted">我已阅读并同意</text>
          <text class="doc-link" @click.stop="openDocument('purchase')">《购买须知》</text>
        </view>
        <view class="muted notes">
          <view>· 虚拟商品，支付成功后立即开通。</view>
          <view v-if="ios">· iPhone 通过 Apple 支付，退款需向 Apple 申请。</view>
          <view v-else>· 支付后可在「我的订单」申请退款，期限和规则见《购买须知》。</view>
        </view>
        <view v-if="unsupported" class="warn">{{ unsupported }}</view>
        <view class="bar">
          <button class="btn btn-primary btn-block" :loading="paying" :disabled="!plan || paying" @click="buy">
            {{ plan ? `立即支付 ¥${yuan(plan.price)}` : '请选择套餐' }}
          </button>
        </view>
        <view v-if="showActivation" class="link center" @click="goActivate">有激活码？去激活 ›</view>
      </template>
    </template>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 64rpx;
}
.tabs {
  display: flex;
  gap: 16rpx;
  padding: 24rpx 32rpx 0;
}
.tab {
  padding: 10rpx 28rpx;
  border-radius: 999rpx;
  border: 1px solid $lemon-line;
  font-size: 26rpx;
  color: $lemon-text;
}
.tab.on {
  background: $lemon-primary;
  border-color: $lemon-primary;
  color: #fff;
}
.head .name {
  font-size: 36rpx;
  font-weight: 600;
  margin-bottom: 8rpx;
}
.plan {
  display: flex;
  align-items: center;
  gap: 20rpx;
  border-width: 2px;
}
.plan.on {
  border-color: $lemon-primary;
  background: var(--accent-soft);
}
.plan.off {
  opacity: 0.55;
}
.plan-main {
  flex: 1;
  min-width: 0;
}
.plan-name {
  font-size: 30rpx;
  font-weight: 600;
}
.plan-sub {
  margin-top: 6rpx;
  font-size: 24rpx;
}
.price {
  font-size: 44rpx;
  font-weight: 700;
  color: $lemon-primary;
  font-variant-numeric: tabular-nums;
}
.yen {
  font-size: 26rpx;
  margin-right: 2rpx;
}
.agree {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 24rpx 32rpx 8rpx;
}
.check {
  width: 32rpx;
  height: 32rpx;
  border-radius: 8rpx;
  border: 1px solid $lemon-line;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22rpx;
  color: #fff;
}
.check.on {
  background: $lemon-primary;
  border-color: $lemon-primary;
}
.doc-link {
  color: $lemon-primary;
  font-size: 26rpx;
}
.notes {
  padding: 8rpx 32rpx;
  font-size: 24rpx;
  line-height: 1.7;
}
.warn {
  margin: 8rpx 32rpx;
  font-size: 24rpx;
  color: $lemon-danger;
}
.bar {
  padding: 24rpx 32rpx 0;
}
.empty-card .title {
  font-size: 32rpx;
  font-weight: 600;
}
.sub {
  margin-top: 12rpx;
  font-size: 26rpx;
  line-height: 1.6;
}
.link {
  margin-top: 20rpx;
  font-size: 26rpx;
  color: $lemon-primary;
}
.link.center {
  text-align: center;
  margin-top: 28rpx;
}
</style>
