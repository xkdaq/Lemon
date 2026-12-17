<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { applyWithdraw, getDistMe, uploadPayeeImage, yuan, type DistMe } from '@/api/dist'
import { assetUrl } from '@/utils/html'
import { usePageTheme } from '@/utils/settings'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 申请提现：系统不会自动打款，管理员审核后手动转到你填写的微信 / 支付宝。
 * 微信：填微信号，最好再上传收款码；支付宝：填账号和真实姓名。上次填写的收款信息会自动带出。
 */
const me = ref<DistMe | null>(null)
const form = reactive({ amount: '', method: 1, account: '', realName: '', qrcodeUrl: '' })
const submitting = ref(false)
const uploading = ref(false)

onLoad(async () => {
  me.value = await getDistMe().catch(() => null)
  if (!me.value) return
  const balance = me.value.totals.balance
  if (balance >= me.value.minWithdraw) form.amount = yuan(balance)
  const p = me.value.lastPayee
  if (p) Object.assign(form, { method: p.method, account: p.account, realName: p.realName ?? '', qrcodeUrl: p.qrcodeUrl ?? '' })
})

const balance = computed(() => me.value?.totals.balance ?? 0)

async function pickQrcode() {
  const r = await uni.chooseImage({ count: 1, sizeType: ['compressed'] }).catch(() => null)
  const path = r?.tempFilePaths?.[0]
  if (!path) return
  uploading.value = true
  try {
    form.qrcodeUrl = await uploadPayeeImage(path)
  } finally {
    uploading.value = false
  }
}

async function submit() {
  if (!me.value) return
  const fen = Math.round(Number(form.amount) * 100)
  if (!fen || fen <= 0) return uni.showToast({ title: '请输入提现金额', icon: 'none' })
  if (fen < me.value.minWithdraw) return uni.showToast({ title: `最低提现 ${yuan(me.value.minWithdraw)} 元`, icon: 'none' })
  if (fen > balance.value) return uni.showToast({ title: '超过可提现余额', icon: 'none' })
  if (!form.account.trim()) return uni.showToast({ title: form.method === 1 ? '请填写微信号' : '请填写支付宝账号', icon: 'none' })
  if (form.method === 2 && !form.realName.trim()) return uni.showToast({ title: '请填写真实姓名', icon: 'none' })
  submitting.value = true
  try {
    await applyWithdraw({
      amount: fen,
      method: form.method,
      account: form.account.trim(),
      realName: form.realName.trim() || undefined,
      qrcodeUrl: form.method === 1 ? form.qrcodeUrl || undefined : undefined,
    })
    uni.showModal({
      title: '已提交',
      content: '管理员审核后会手动转账到你填写的账户，可以在「提现记录」查看进度。',
      showCancel: false,
      success: () => uni.navigateBack(),
    })
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view v-if="me" class="page">
    <view class="hero">
      <view class="hero-label">可提现余额</view>
      <view class="hero-num"><text class="yen">¥</text>{{ yuan(balance) }}</view>
      <view class="hero-sub">满 {{ yuan(me.minWithdraw) }} 元可提现；同一时间只能有一笔在审核</view>
    </view>

    <view class="card form">
      <view class="label">提现金额（元）</view>
      <input v-model="form.amount" type="digit" class="input" placeholder="请输入金额" />

      <view class="label">收款方式</view>
      <view class="methods">
        <view class="method" :class="{ on: form.method === 1 }" @click="form.method = 1">微信</view>
        <view class="method" :class="{ on: form.method === 2 }" @click="form.method = 2">支付宝</view>
      </view>

      <template v-if="form.method === 1">
        <view class="label">微信号</view>
        <input v-model="form.account" class="input" maxlength="64" placeholder="用于管理员加你转账" />
        <view class="label">收款码 <text class="muted small">（选填，上传后转账更快）</text></view>
        <view class="qr-row">
          <image v-if="form.qrcodeUrl" :src="assetUrl(form.qrcodeUrl)" class="qr" mode="aspectFill" @click="pickQrcode" />
          <view v-else class="qr add" @click="pickQrcode">{{ uploading ? '上传中' : '+ 上传' }}</view>
          <text v-if="form.qrcodeUrl" class="muted small del" @click="form.qrcodeUrl = ''">删除</text>
        </view>
      </template>
      <template v-else>
        <view class="label">支付宝账号</view>
        <input v-model="form.account" class="input" maxlength="64" placeholder="手机号或邮箱" />
        <view class="label">真实姓名</view>
        <input v-model="form.realName" class="input" maxlength="32" placeholder="支付宝实名认证的姓名" />
      </template>
    </view>

    <view class="bar">
      <button class="btn btn-primary btn-block" :loading="submitting" :disabled="submitting" @click="submit">提交申请</button>
      <view class="muted note">提现由管理员审核后手动转账，请确认收款信息正确。</view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 64rpx;
}
.yen {
  font-size: 40rpx;
  margin-right: 4rpx;
}
.label {
  margin: 24rpx 0 12rpx;
  font-size: 26rpx;
  color: $lemon-muted;
}
.label:first-child {
  margin-top: 0;
}
.input {
  padding: 22rpx 26rpx;
  border-radius: 20rpx;
  background: $lemon-bg;
  color: $lemon-text;
  font-size: 29rpx;
}
.methods {
  display: flex;
  gap: 18rpx;
}
.method {
  flex: 1;
  padding: 18rpx 0;
  text-align: center;
  background: $lemon-bg;
  color: $lemon-muted;
  border: 2rpx solid transparent;
  border-radius: 20rpx;
  font-size: 27rpx;
  font-weight: 500;
}
.method.on {
  border-color: $lemon-text;
  color: $lemon-text;
  background: $lemon-subtle;
}
.qr-row {
  display: flex;
  align-items: flex-end;
  gap: 20rpx;
}
.qr {
  width: 180rpx;
  height: 180rpx;
  border-radius: 16rpx;
}
.qr.add {
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px dashed $lemon-line;
  color: $lemon-muted;
  font-size: 26rpx;
}
.small {
  font-size: 24rpx;
}
.del {
  padding-bottom: 8rpx;
}
.bar {
  padding: 24rpx 32rpx 0;
}
.note {
  margin-top: 16rpx;
  text-align: center;
  font-size: 24rpx;
}
</style>
