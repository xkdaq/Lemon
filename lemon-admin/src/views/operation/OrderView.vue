<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as api from '@/api/pay'
import { listModules } from '@/api/content'
import type { ExamModule } from '@/types/content'

/**
 * 订单管理：小程序虚拟支付的订单。发货以微信推送为准，另有每分钟的对账兜底；
 * 详情里可以「同步微信状态」立即查一次，或直接发起退款（苹果支付的订单只能由用户向 Apple 申请）。
 * 地址带 ?kw= 时（从用户详情跳过来）预填搜索词。
 */
const router = useRouter()
const route = useRoute()
const modules = ref<ExamModule[]>([])
const summary = ref<api.Summary | null>(null)
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: typeof route.query.kw === 'string' ? route.query.kw : '',
  moduleId: undefined as number | undefined,
  status: undefined as number | undefined,
  payChannel: undefined as number | undefined,
  range: null as [string, string] | null,
})
const list = ref<api.Order[]>([])
const total = ref(0)
const loading = ref(false)

function filters() {
  return {
    keyword: query.keyword.trim() || undefined,
    moduleId: query.moduleId,
    status: query.status,
    payChannel: query.payChannel,
    from: query.range?.[0],
    to: query.range?.[1],
  }
}

async function load() {
  loading.value = true
  try {
    const res = await api.pageOrders({ pageNum: query.pageNum, pageSize: query.pageSize, ...filters() })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function loadSummary() {
  summary.value = await api.orderSummary()
}

function search() {
  query.pageNum = 1
  load()
}

onMounted(async () => {
  modules.value = await listModules()
  load()
  loadSummary()
})

const monthPercent = computed(() =>
  summary.value ? Math.min(100, Math.round((summary.value.monthAmount * 100) / summary.value.monthLimit)) : 0,
)

async function exportCsv() {
  await api.exportOrders(filters())
}

// ---- 详情 ----
const detailVisible = ref(false)
const detail = ref<api.OrderDetail | null>(null)
const detailLoading = ref(false)

async function openDetail(o: api.Order) {
  detail.value = null
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await api.getOrder(o.id)
  } finally {
    detailLoading.value = false
  }
}

async function sync() {
  if (!detail.value) return
  detailLoading.value = true
  try {
    const before = detail.value.order.status
    detail.value = await api.syncOrder(detail.value.order.id)
    ElMessage.success(detail.value.order.status !== before ? `已同步：${detail.value.order.statusText}` : '微信侧状态没有变化')
    load()
    loadSummary()
  } finally {
    detailLoading.value = false
  }
}

const remaining = (o: api.Order) => (o.paidAmount ?? o.amount) - o.refundAmount
const canRefund = (o: api.Order) => o.status === 1 && o.payChannel !== 2 && !o.hasPendingRefund && remaining(o) > 0

// ---- 退款 ----
const refundVisible = ref(false)
const refundForm = reactive({ amountYuan: 0, remark: '' })
const refunding = ref(false)

function openRefund() {
  if (!detail.value) return
  refundForm.amountYuan = remaining(detail.value.order) / 100
  refundForm.remark = ''
  refundVisible.value = true
}

async function doRefund() {
  if (!detail.value) return
  const o = detail.value.order
  const amount = Math.round(refundForm.amountYuan * 100)
  refunding.value = true
  try {
    await api.refundOrder(o.id, { amount, remark: refundForm.remark.trim() || undefined })
    ElMessage.success('已向微信发起退款，结果以微信通知为准')
    refundVisible.value = false
    detail.value = await api.getOrder(o.id)
    load()
  } finally {
    refunding.value = false
  }
}

const platformText = (p: string | null) =>
  ({ android: '安卓', ios: 'iPhone', windows: 'Windows', mac: 'Mac', devtools: '开发者工具' })[p ?? ''] ?? (p || '—')

const R = (r: unknown) => r as api.Order
const day = (t: string) => t.slice(0, 10)
const hm = (t: string) => t.slice(11, 16)
const userTitle = (u: NonNullable<api.Order['user']>) =>
  `${u.nickname ?? ''}（${u.username ?? ''}）${u.phone ? ' ' + u.phone : ''} · ID ${u.id}`
const openUser = (id: number) => router.push({ name: 'appUserDetail', params: { id } })
const timeTitle = (o: api.Order) => `下单 ${o.createdAt}` + (o.paidAt ? `\n支付 ${o.paidAt}` : '')
</script>

<template>
  <div class="page-card">
    <div v-if="summary" class="summary">
      <div class="stat">
        <div class="stat-label">今日收款</div>
        <div class="stat-value">¥{{ api.yuan(summary.todayAmount) }}</div>
        <div class="sub">{{ summary.todayCount }} 笔</div>
      </div>
      <div class="stat">
        <div class="stat-label">昨日收款</div>
        <div class="stat-value">¥{{ api.yuan(summary.yesterdayAmount) }}</div>
        <div class="sub">{{ summary.yesterdayCount }} 笔</div>
      </div>
      <div class="stat wide">
        <div class="stat-label">本月收款（个人主体月限额 {{ api.yuan(summary.monthLimit / 10000) }} 万）</div>
        <div class="stat-value">¥{{ api.yuan(summary.monthAmount) }}<span class="sub"> · {{ summary.monthCount }} 笔 · 退款 ¥{{ api.yuan(summary.monthRefund) }}</span></div>
        <el-progress :percentage="monthPercent" :status="monthPercent >= 90 ? 'exception' : monthPercent >= 70 ? 'warning' : undefined" :stroke-width="6" />
      </div>
      <div class="stat link" @click="router.push('/operation/refunds')">
        <div class="stat-label">待审核退款</div>
        <div class="stat-value" :class="{ warn: summary.pendingRefunds > 0 }">{{ summary.pendingRefunds }}</div>
        <div class="sub">去处理 ›</div>
      </div>
    </div>

    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="订单号 / 微信单号 / 手机号 / 用户名" clearable style="width: 250px" @keyup.enter="search" @clear="search" />
      <el-select v-model="query.moduleId" placeholder="全部模块" clearable style="width: 120px" @change="search">
        <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
      </el-select>
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 110px" @change="search">
        <el-option v-for="(s, k) in api.ORDER_STATUS" :key="k" :label="s.label" :value="Number(k)" />
      </el-select>
      <el-select v-model="query.payChannel" placeholder="全部渠道" clearable style="width: 110px" @change="search">
        <el-option label="微信支付" :value="1" />
        <el-option label="苹果" :value="2" />
      </el-select>
      <el-date-picker v-model="query.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="下单开始" end-placeholder="结束" style="width: 240px" @change="search" />
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="spacer" />
      <el-button icon="Download" @click="exportCsv">导出</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行看订单详情 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="order-table"
      row-class-name="clickable"
      @row-click="(r: unknown) => openDetail(R(r))"
    >
      <el-table-column label="订单号 / 渠道">
        <template #default="{ row: r }">
          <div class="mono nowrap">{{ R(r).orderNo }}</div>
          <div class="sub">
            <span class="nowrap">{{ api.channelText(R(r)) }}</span> · <span class="nowrap">{{ platformText(R(r).platform) }}</span>
            <el-tag v-if="R(r).env === 1" size="small" type="info" class="env">沙箱</el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="用户">
        <template #default="{ row: r }">
          <div v-if="R(r).user" :title="userTitle(R(r).user!)">
            <a class="name" @click.stop="openUser(R(r).user!.id)">{{ R(r).user!.nickname || R(r).user!.username || `ID ${R(r).user!.id}` }}</a>
            <div class="sub nowrap">{{ R(r).user!.phone || R(r).user!.username || '' }}</div>
          </div>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="模块 / 套餐">
        <template #default="{ row: r }">
          <div class="goods">
            <div>{{ R(r).moduleName }} · {{ R(r).planName }}</div>
            <div v-if="R(r).appName" class="sub">{{ R(r).appName }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="金额 / 状态">
        <template #default="{ row: r }">
          <div class="nowrap money">¥{{ api.yuan(R(r).paidAmount ?? R(r).amount) }}</div>
          <div v-if="R(r).refundAmount > 0" class="sub danger nowrap">已退 ¥{{ api.yuan(R(r).refundAmount) }}</div>
          <div class="tags">
            <el-tag :type="api.ORDER_STATUS[R(r).status]?.type" size="small">{{ R(r).statusText }}</el-tag>
            <el-tag v-if="R(r).hasPendingRefund" type="warning" size="small" effect="plain">退款待审</el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="下单时间">
        <template #default="{ row: r }">
          <div :title="timeTitle(R(r))">
            <div class="nowrap">{{ day(R(r).createdAt) }}</div>
            <div class="sub nowrap">{{ hm(R(r).createdAt) }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="58" align="right">
        <template #default="{ row: r }">
          <el-button link type="primary" @click.stop="openDetail(R(r))">详情</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      layout="total, sizes, prev, pager, next"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
      @size-change="search"
    />

    <el-drawer v-model="detailVisible" title="订单详情" size="640px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="drawer-actions">
            <el-tag :type="api.ORDER_STATUS[detail.order.status]?.type">{{ detail.order.statusText }}</el-tag>
            <span class="spacer" />
            <el-button v-if="detail.order.status === 0 || detail.order.status === 2 || detail.order.status === 3" size="small" icon="Refresh" @click="sync">同步微信状态</el-button>
            <el-button v-if="canRefund(detail.order)" size="small" type="danger" plain @click="openRefund">发起退款</el-button>
          </div>
          <el-alert v-if="detail.order.payChannel === 2 && detail.order.status === 1" type="info" :closable="false" show-icon class="mb"
                    title="苹果支付的订单不能由我们退款；用户向 Apple 申请退款成功后，系统会自动收回有效期。" />
          <el-alert v-if="detail.order.hasPendingRefund" type="warning" :closable="false" show-icon class="mb"
                    title="该订单有待审核的退款申请，请到「退款申请」处理。" />
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="订单号" :span="2"><span class="mono">{{ detail.order.orderNo }}</span></el-descriptions-item>
            <el-descriptions-item label="用户" :span="2">
              <template v-if="detail.order.user">{{ detail.order.user.nickname }}（{{ detail.order.user.username }}）{{ detail.order.user.phone }}</template>
            </el-descriptions-item>
            <el-descriptions-item label="小程序" :span="2">{{ detail.order.appName ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="模块">{{ detail.order.moduleName }}</el-descriptions-item>
            <el-descriptions-item label="套餐">{{ detail.order.planName }}（{{ api.validityText(detail.order) }}）</el-descriptions-item>
            <el-descriptions-item label="订单金额">¥{{ api.yuan(detail.order.amount) }}</el-descriptions-item>
            <el-descriptions-item label="实付">{{ detail.order.paidAmount != null ? `¥${api.yuan(detail.order.paidAmount)}` : '—' }}</el-descriptions-item>
            <el-descriptions-item label="已退">¥{{ api.yuan(detail.order.refundAmount) }}</el-descriptions-item>
            <el-descriptions-item label="渠道 / 设备">{{ api.channelText(detail.order) }} / {{ platformText(detail.order.platform) }}{{ detail.order.env === 1 ? '（沙箱）' : '' }}</el-descriptions-item>
            <el-descriptions-item label="下单时间">{{ detail.order.createdAt }}</el-descriptions-item>
            <el-descriptions-item label="支付时间">{{ detail.order.paidAt ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="开通前到期">{{ detail.order.accessBefore ?? (detail.order.paidAt ? '未开通' : '—') }}</el-descriptions-item>
            <el-descriptions-item label="开通后到期">{{ detail.order.accessAfter ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="微信单号" :span="2"><span class="mono">{{ detail.order.wxOrderNo ?? '—' }}</span></el-descriptions-item>
            <el-descriptions-item label="交易单号" :span="2"><span class="mono">{{ detail.order.wxTransactionId ?? '—' }}</span></el-descriptions-item>
            <el-descriptions-item v-if="detail.order.closedAt" label="关闭" :span="2">{{ detail.order.closedAt }} {{ detail.order.closeReason }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.order.failMsg" label="微信报错" :span="2"><span class="mono fail-msg">{{ detail.order.failMsg }}</span></el-descriptions-item>
            <el-descriptions-item label="分销分成" :span="2">
              <template v-if="detail.commission">
                {{ detail.commission.distributorName }}（邀请码 {{ detail.commission.inviteCode }}）· {{ Number(detail.commission.ratio) }}% ·
                ¥{{ api.yuan(detail.commission.amount) }}
                <span v-if="detail.commission.reversedAmount > 0" class="sub danger">（退款扣回 ¥{{ api.yuan(detail.commission.reversedAmount) }}）</span>
              </template>
              <span v-else class="sub">无（不是分销用户邀请来的）</span>
            </el-descriptions-item>
            <el-descriptions-item label="openid" :span="2"><span class="mono sub">{{ detail.order.openid }}</span></el-descriptions-item>
          </el-descriptions>

          <div class="section-title">退款记录</div>
          <el-table :data="detail.refunds" border size="small" empty-text="没有退款">
            <el-table-column label="时间" width="150">
              <template #default="{ row }">{{ (row as api.Refund).createdAt }}</template>
            </el-table-column>
            <el-table-column label="来源" width="80">
              <template #default="{ row }">{{ api.REFUND_SOURCE[(row as api.Refund).source] }}</template>
            </el-table-column>
            <el-table-column label="金额" width="70">
              <template #default="{ row }">¥{{ api.yuan((row as api.Refund).amount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="api.REFUND_STATUS[(row as api.Refund).status]?.type" size="small">{{ api.REFUND_STATUS[(row as api.Refund).status]?.label }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="说明" min-width="140">
              <template #default="{ row }">
                <div>{{ (row as api.Refund).reason }}</div>
                <div v-if="(row as api.Refund).rejectReason" class="sub">拒绝：{{ (row as api.Refund).rejectReason }}</div>
                <div v-if="(row as api.Refund).failReason" class="sub danger">失败：{{ (row as api.Refund).failReason }}</div>
                <div v-if="(row as api.Refund).adminName" class="sub">处理人：{{ (row as api.Refund).adminName }}</div>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="refundVisible" title="发起退款" width="440px">
      <el-form :model="refundForm" label-width="80px">
        <el-form-item label="退款金额">
          <el-input-number v-model="refundForm.amountYuan" :min="0.01" :max="detail ? remaining(detail.order) / 100 : 0" :precision="2" />
          <span class="sub" style="margin-left: 8px">元</span>
          <div class="form-hint">全额退款会收回这笔订单开通的有效期；部分退款（补偿）不收回。原路退回，一般几分钟到账。</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="refundForm.remark" maxlength="200" placeholder="选填，仅后台可见" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="refundVisible = false">取消</el-button>
        <el-button type="danger" :loading="refunding" @click="doRefund">确认退款</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.summary {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
.stat {
  flex: 1;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.stat.wide {
  flex: 2;
}
.stat.link {
  cursor: pointer;
}
.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.stat-value {
  margin: 4px 0;
  font-size: 22px;
  font-weight: 600;
}
.stat-value.warn {
  color: var(--el-color-warning);
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  font-weight: normal;
}
.danger {
  color: var(--el-color-danger);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
}
/* 微信报错可能是一长串英文，允许在单词中间换行 */
.fail-msg {
  word-break: break-all;
}
.nowrap {
  white-space: nowrap;
}
.muted {
  color: var(--admin-muted);
}
/* 订单号 20 位，等宽小一号字，不换行 */
.order-table .mono {
  font-size: 11px;
  color: var(--admin-ink);
}
.env {
  margin-left: 4px;
  vertical-align: 1px;
}
.name {
  display: block;
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
  color: var(--admin-ink);
  cursor: pointer;
}
.name:hover {
  color: var(--el-color-primary);
  text-decoration: underline;
}
.goods {
  min-width: 84px;
}
.money {
  font-weight: 500;
}
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 2px;
}
.order-table :deep(.clickable) {
  cursor: pointer;
}
.order-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.drawer-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.drawer-actions .spacer {
  flex: 1;
}
.mb {
  margin-bottom: 12px;
}
.section-title {
  margin: 20px 0 8px;
  font-weight: 600;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
