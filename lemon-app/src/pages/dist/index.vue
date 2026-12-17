<script setup lang="ts">
import { getCurrentInstance, ref } from 'vue'
import { onPullDownRefresh, onReachBottom, onShareAppMessage, onShow } from '@dcloudio/uni-app'
import brand from '@/brand.json'
import {
  downloadQrcode, getDistMe, listCommissions, listInvitees, listWithdrawals, yuan,
  type Commission, type DistMe, type Invitee, type Withdrawal,
} from '@/api/dist'
import { isLoggedIn } from '@/utils/auth'
import { appName, homeSlogan, shareTitle } from '@/utils/features'
import { usePageTheme } from '@/utils/settings'
import EmptyState from '@/components/EmptyState.vue'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 分销中心：只有后台设置的分销用户能进。分享卡片 / 海报 / 邀请链接带上邀请码，
 * 通过它注册的新用户以后在小程序购买，按实付金额 × 比例给你分成；分成可以申请提现，管理员审核后手动转账。
 */
const me = ref<DistMe | null>(null)
const loaded = ref(false)
const tab = ref<'commissions' | 'invitees' | 'withdrawals'>('commissions')

const commissions = ref<Commission[]>([])
const invitees = ref<Invitee[]>([])
const withdrawals = ref<Withdrawal[]>([])
const totals = { commissions: 0, invitees: 0, withdrawals: 0 }
const pages = { commissions: 0, invitees: 0, withdrawals: 0 }
const listLoading = ref(false)

async function loadMe() {
  me.value = await getDistMe().catch(() => null)
  loaded.value = true
}

async function loadList(reset = false) {
  const key = tab.value
  if (listLoading.value) return
  const list = key === 'commissions' ? commissions : key === 'invitees' ? invitees : withdrawals
  if (!reset && pages[key] > 0 && list.value.length >= totals[key]) return
  listLoading.value = true
  try {
    const next = reset ? 1 : pages[key] + 1
    const r = key === 'commissions' ? await listCommissions(next) : key === 'invitees' ? await listInvitees(next) : await listWithdrawals(next)
    pages[key] = next
    totals[key] = r.total
    ;(list.value as unknown[]) = reset ? r.list : [...(list.value as unknown[]), ...r.list]
  } finally {
    listLoading.value = false
  }
}

function switchTab(t: typeof tab.value) {
  tab.value = t
  loadList(true)
}

async function refresh() {
  await loadMe()
  if (me.value) await loadList(true)
}

onShow(() => {
  if (!isLoggedIn()) {
    uni.redirectTo({ url: '/pages/login/index' })
    return
  }
  refresh()
})
onPullDownRefresh(() => refresh().finally(() => uni.stopPullDownRefresh()))
onReachBottom(() => loadList())

// 转发：分享首页并带上邀请码（标题用普通分享标题，不写返利）
onShareAppMessage(() => ({
  title: shareTitle.value,
  path: me.value ? `/pages/index/index?inviter=${me.value.inviteCode}` : '/pages/index/index',
}))

const inviteLink = () => {
  // #ifdef H5
  return `${location.origin}/?inviter=${me.value?.inviteCode ?? ''}`
  // #endif
  // #ifndef H5
  return ''
  // #endif
}

function copy(text: string, tip = '已复制') {
  uni.setClipboardData({ data: text, success: () => uni.showToast({ title: tip, icon: 'none' }) })
}

const goWithdraw = () => uni.navigateTo({ url: '/pages/dist/withdraw' })

// ---- 海报（小程序）：品牌 + 专属小程序码，画在离屏 canvas 上，再用图片预览打开，长按保存 / 转发 ----
const instance = getCurrentInstance()
const W = 600
const H = 920

function canvasNode(): Promise<{ node: any }> {
  return new Promise((resolve, reject) => {
    uni.createSelectorQuery().in(instance?.proxy).select('#poster').fields({ node: true, size: true }, () => {})
      .exec((res: any[]) => (res?.[0]?.node ? resolve(res[0]) : reject(new Error('canvas 未就绪'))))
  })
}

function loadImage(canvas: any, src: string): Promise<any> {
  return new Promise((resolve, reject) => {
    const img = canvas.createImage()
    img.onload = () => resolve(img)
    img.onerror = () => reject(new Error('图片加载失败'))
    img.src = src
  })
}

function roundRect(ctx: any, x: number, y: number, w: number, h: number, r: number) {
  ctx.beginPath()
  ctx.moveTo(x + r, y)
  ctx.arcTo(x + w, y, x + w, y + h, r)
  ctx.arcTo(x + w, y + h, x, y + h, r)
  ctx.arcTo(x, y + h, x, y, r)
  ctx.arcTo(x, y, x + w, y, r)
  ctx.closePath()
}

async function makePoster() {
  if (!me.value) return
  // #ifdef MP-WEIXIN
  uni.showLoading({ title: '生成中', mask: true })
  try {
    const env = uni.getAccountInfoSync().miniProgram.envVersion || 'release'
    const qrPath = await downloadQrcode(env)
    const { node: canvas } = await canvasNode()
    canvas.width = W
    canvas.height = H
    const ctx = canvas.getContext('2d')
    const color = brand.themeColor || '#181a18'
    // 背景（素白墨青）
    ctx.fillStyle = '#f5f6f5'
    ctx.fillRect(0, 0, W, H)
    ctx.fillStyle = color
    ctx.fillRect(0, 0, W, 240)
    ctx.fillStyle = '#b6cc26'
    ctx.fillRect(0, 234, W, 6)
    ctx.textAlign = 'center'
    ctx.fillStyle = '#ffffff'
    ctx.font = 'bold 52px sans-serif'
    ctx.fillText(appName.value, W / 2, 112)
    ctx.font = '28px sans-serif'
    ctx.fillText(homeSlogan.value, W / 2, 168)
    // 卡片 + 小程序码
    ctx.fillStyle = '#ffffff'
    roundRect(ctx, 50, 200, W - 100, 650, 28)
    ctx.fill()
    ctx.fillStyle = '#181a18'
    ctx.font = 'bold 34px sans-serif'
    ctx.fillText('一起刷题备考', W / 2, 290)
    const qr = await loadImage(canvas, qrPath)
    ctx.drawImage(qr, (W - 340) / 2, 330, 340, 340)
    ctx.fillStyle = '#7c827c'
    ctx.font = '26px sans-serif'
    ctx.fillText('长按识别小程序码', W / 2, 730)
    ctx.font = '22px sans-serif'
    ctx.fillText(`邀请码 ${me.value.inviteCode}`, W / 2, 780)
    const file: string = await new Promise((resolve, reject) =>
      uni.canvasToTempFilePath({ canvas, fileType: 'jpg', quality: 0.92, success: (r) => resolve(r.tempFilePath), fail: reject } as any))
    uni.hideLoading()
    uni.previewImage({ urls: [file], current: file })
  } catch (e) {
    uni.hideLoading()
    uni.showModal({ title: '生成海报失败', content: e instanceof Error ? e.message : '请稍后再试', showCancel: false })
  }
  // #endif
}

const STATUS_W: Record<number, string> = { 0: '审核中', 1: '已打款', 2: '未通过' }
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <EmptyState
      v-if="loaded && !me"
      icon="lock"
      title="暂未开通分销"
      desc="分销资格由管理员开通，如有需要可在设置中联系客服"
    />

    <template v-if="me">
      <view class="hero">
        <view class="hero-label">可提现余额</view>
        <view class="hero-num" :class="{ neg: me.totals.balance < 0 }"><text class="yen">¥</text>{{ yuan(me.totals.balance) }}</view>
        <view class="hero-sub">
          累计分成 ¥{{ yuan(me.totals.commission) }} · 已提现 ¥{{ yuan(me.totals.withdrawn) }}<text v-if="me.totals.reviewing > 0"> · 审核中 ¥{{ yuan(me.totals.reviewing) }}</text>
        </view>
        <view v-if="me.totals.balance < 0" class="hero-sub warn">有已提现的订单被退款，差额会从以后的分成里扣</view>
      </view>

      <view class="card stats">
        <view class="stat"><view class="num">{{ me.totals.invited }}</view><view class="muted">邀请人数</view></view>
        <view class="stat"><view class="num">{{ me.totals.paidUsers }}</view><view class="muted">付费人数</view></view>
        <view class="stat"><view class="num">{{ Number(me.ratio) }}%</view><view class="muted">分成比例</view></view>
      </view>

      <view class="card invite">
        <view class="row">
          <text class="muted">我的邀请码</text>
          <text class="code" @click="copy(me.inviteCode)">{{ me.inviteCode }}</text>
        </view>
        <view class="muted tip">新用户通过你的分享注册后，以后在小程序购买，你都能按比例分成。</view>
        <!-- #ifdef MP-WEIXIN -->
        <view class="actions">
          <button class="btn btn-primary act" open-type="share">邀请好友</button>
          <view class="btn btn-ghost act" @click="makePoster">生成海报</view>
        </view>
        <!-- #endif -->
        <!-- #ifdef H5 -->
        <view class="link-box">
          <text class="link">{{ inviteLink() }}</text>
          <view class="btn btn-small btn-primary" @click="copy(inviteLink(), '邀请链接已复制')">复制链接</view>
        </view>
        <!-- #endif -->
      </view>

      <view class="withdraw-bar">
        <view class="btn btn-block" :class="me.totals.balance >= me.minWithdraw ? 'btn-primary' : ''" @click="goWithdraw">申请提现</view>
        <view class="muted min">满 {{ yuan(me.minWithdraw) }} 元可提现，管理员审核后手动转账</view>
      </view>

      <view class="tabs">
        <view class="tab" :class="{ on: tab === 'commissions' }" @click="switchTab('commissions')">分成记录</view>
        <view class="tab" :class="{ on: tab === 'invitees' }" @click="switchTab('invitees')">邀请的用户</view>
        <view class="tab" :class="{ on: tab === 'withdrawals' }" @click="switchTab('withdrawals')">提现记录</view>
      </view>

      <view v-if="tab === 'commissions'" class="card list-card">
        <view v-for="c in commissions" :key="c.id" class="list-row item">
          <view class="grow">
            <view>{{ c.buyerName }} · {{ c.moduleName }}</view>
            <view class="muted small">{{ c.createdAt }} · 实付 ¥{{ yuan(c.orderAmount) }} × {{ Number(c.ratio) }}%</view>
          </view>
          <view class="right">
            <view class="amount">+¥{{ yuan(c.amount) }}</view>
            <view v-if="c.reversedAmount > 0" class="small danger">退款扣回 ¥{{ yuan(c.reversedAmount) }}</view>
          </view>
        </view>
        <view v-if="!commissions.length && !listLoading" class="muted none">还没有分成</view>
      </view>

      <view v-if="tab === 'invitees'" class="card list-card">
        <view v-for="u in invitees" :key="u.id" class="list-row item">
          <view class="grow">
            <view>{{ u.name }} <text class="muted small">{{ u.phone }}</text></view>
            <view class="muted small">{{ u.invitedAt }} 注册</view>
          </view>
          <view class="right small" :class="u.paid ? 'ok' : 'muted'">{{ u.paid ? `已付费 · ¥${yuan(u.commission)}` : '未付费' }}</view>
        </view>
        <view v-if="!invitees.length && !listLoading" class="muted none">还没有邀请到用户</view>
      </view>

      <view v-if="tab === 'withdrawals'" class="card list-card">
        <view v-for="w in withdrawals" :key="w.id" class="list-row item">
          <view class="grow">
            <view>{{ w.method === 2 ? '支付宝' : '微信' }} {{ w.account }}</view>
            <view class="muted small">{{ w.createdAt }}</view>
            <view v-if="w.status === 2 && w.rejectReason" class="small danger">未通过：{{ w.rejectReason }}</view>
          </view>
          <view class="right">
            <view class="amount">¥{{ yuan(w.amount) }}</view>
            <view class="small" :class="w.status === 1 ? 'ok' : w.status === 2 ? 'danger' : 'warn'">{{ STATUS_W[w.status] }}</view>
          </view>
        </view>
        <view v-if="!withdrawals.length && !listLoading" class="muted none">还没有提现记录</view>
      </view>
    </template>

    <!-- #ifdef MP-WEIXIN -->
    <canvas type="2d" id="poster" class="poster-canvas" />
    <!-- #endif -->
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
.neg {
  color: $lemon-danger;
}
.warn {
  color: $lemon-warning;
}
.stats {
  display: flex;
}
.stat {
  flex: 1;
  text-align: center;
}
.num {
  font-size: 40rpx;
  font-weight: 700;
  color: $lemon-text;
}
.invite .row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.code {
  font-size: 38rpx;
  font-weight: 600;
  letter-spacing: 6rpx;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}
.tip {
  margin-top: 12rpx;
  font-size: 24rpx;
}
.actions {
  display: flex;
  gap: 20rpx;
  margin-top: 24rpx;
}
.act {
  flex: 1;
  margin: 0;
  line-height: 1.4;
}
.link-box {
  display: flex;
  align-items: center;
  gap: 16rpx;
  margin-top: 20rpx;
}
.link {
  flex: 1;
  font-size: 24rpx;
  word-break: break-all;
  color: $lemon-muted;
}
.withdraw-bar {
  padding: 8rpx 32rpx 0;
}
.min {
  margin-top: 12rpx;
  text-align: center;
  font-size: 24rpx;
}
.tabs {
  display: flex;
  gap: 14rpx;
  padding: 32rpx 32rpx 0;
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
.item {
  align-items: flex-start;
}
.grow {
  flex: 1;
  min-width: 0;
  font-size: 28rpx;
}
.right {
  text-align: right;
  flex-shrink: 0;
}
.amount {
  font-size: 30rpx;
  font-weight: 600;
}
.small {
  font-size: 24rpx;
}
.ok {
  color: $lemon-success;
}
.danger {
  color: $lemon-danger;
}
.none {
  padding: 40rpx 0;
  text-align: center;
}
.empty .title {
  font-size: 32rpx;
  font-weight: 600;
}
.sub {
  margin-top: 12rpx;
}
.poster-canvas {
  position: fixed;
  left: -10000px;
  top: 0;
  width: 600px;
  height: 920px;
}
</style>
