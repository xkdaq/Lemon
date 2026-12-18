<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/pay'
import { refreshBadges } from '@/utils/menuBadges'

/**
 * 退款申请：用户在「我的订单」里申请（支付后 N 天内，系统参数 app.refund_days）。
 * 同意后调微信原路退款，全额退款会收回该订单开通的有效期；拒绝要填理由，用户能看到。
 */
const router = useRouter()
/** status = -1 表示全部 */
const query = reactive({ pageNum: 1, pageSize: 20, keyword: '', status: 0 })
const list = ref<api.Refund[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageRefunds({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      keyword: query.keyword.trim() || undefined,
      status: query.status >= 0 ? query.status : undefined,
    })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
  refreshBadges()
}

function search() {
  query.pageNum = 1
  load()
}
onMounted(load)

// ---- 同意 ----
const approveVisible = ref(false)
const approving = ref<api.Refund | null>(null)
const approveYuan = ref(0)
const submitting = ref(false)

function openApprove(r: api.Refund) {
  approving.value = r
  approveYuan.value = r.amount / 100
  approveVisible.value = true
}

async function doApprove() {
  const r = approving.value
  if (!r) return
  submitting.value = true
  try {
    await api.approveRefund(r.id, Math.round(approveYuan.value * 100))
    ElMessage.success('已同意，正在原路退款，结果以微信通知为准')
    approveVisible.value = false
    load()
  } finally {
    submitting.value = false
  }
}

async function reject(r: api.Refund) {
  const { value } = await ElMessageBox.prompt('拒绝理由（用户能在订单详情里看到）', '拒绝退款', {
    inputPlaceholder: '如：已超过退款期限 / 已刷题较多',
    inputValidator: (v) => (v && v.trim() ? true : '请填写拒绝理由'),
    confirmButtonText: '拒绝',
    inputType: 'textarea',
  })
  await api.rejectRefund(r.id, value.trim())
  ElMessage.success('已拒绝')
  load()
}

const R = (r: unknown) => r as api.Refund
const day = (t: string) => t.slice(0, 10)
const hm = (t: string) => t.slice(11, 16)
const userTitle = (u: NonNullable<api.Refund['user']>) =>
  `${u.nickname ?? ''}（${u.username ?? ''}）${u.phone ? ' ' + u.phone : ''} · ID ${u.id}`
const openUser = (id: number) => router.push({ name: 'appUserDetail', params: { id } })
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button :value="0">待审核</el-radio-button>
        <el-radio-button :value="1">退款中</el-radio-button>
        <el-radio-button :value="2">已退款</el-radio-button>
        <el-radio-button :value="3">已拒绝</el-radio-button>
        <el-radio-button :value="-1">全部</el-radio-button>
      </el-radio-group>
      <el-input v-model="query.keyword" placeholder="订单号 / 手机号 / 用户名" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
      <el-button icon="Search" @click="search">查询</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="list" table-layout="auto" class="refund-table">
      <el-table-column label="申请时间">
        <template #default="{ row: r }">
          <div :title="R(r).createdAt">
            <div class="nowrap">{{ day(R(r).createdAt) }}</div>
            <div class="sub nowrap">{{ hm(R(r).createdAt) }}</div>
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
      <el-table-column label="订单">
        <template #default="{ row: r }">
          <div class="mono nowrap">{{ R(r).orderNo }}</div>
          <div class="sub">{{ R(r).moduleName }} · {{ R(r).planName }}</div>
          <div v-if="R(r).paidAt" class="sub" :title="`支付于 ${R(r).paidAt}`">
            支付于 <span class="nowrap">{{ R(r).paidAt!.slice(0, 16) }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="金额 / 状态">
        <template #default="{ row: r }">
          <div class="nowrap money">¥{{ api.yuan(R(r).amount) }}</div>
          <div class="sub">实付 <span class="nowrap">¥{{ api.yuan(R(r).orderAmount) }}</span></div>
          <el-tag :type="api.REFUND_STATUS[R(r).status]?.type" size="small" class="status">{{ api.REFUND_STATUS[R(r).status]?.label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="来源 / 原因 / 处理">
        <template #default="{ row: r }">
          <div class="reason-cell">
            <div class="sub">{{ api.REFUND_SOURCE[R(r).source] }}</div>
            <div v-if="R(r).reason" class="clamp2" :title="R(r).reason!">{{ R(r).reason }}</div>
            <div v-if="R(r).rejectReason" class="sub clamp2" :title="R(r).rejectReason!">拒绝：{{ R(r).rejectReason }}</div>
            <div v-if="R(r).failReason" class="sub danger clamp2" :title="R(r).failReason!">失败：{{ R(r).failReason }}</div>
            <div v-if="R(r).adminName" class="sub" :title="R(r).reviewedAt ?? ''">
              {{ R(r).adminName }} · <span class="nowrap">{{ R(r).reviewedAt?.slice(5, 16) }}</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100" align="right">
        <template #default="{ row: r }">
          <div v-if="R(r).status === 0" class="ops">
            <el-button link type="danger" @click.stop="openApprove(R(r))">同意</el-button>
            <el-button link class="muted-danger" @click.stop="reject(R(r))">拒绝</el-button>
          </div>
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

    <el-dialog v-model="approveVisible" title="同意退款" width="440px">
      <template v-if="approving">
        <p class="sub">订单 {{ approving.orderNo }} · {{ approving.moduleName }}「{{ approving.planName }}」</p>
        <el-form label-width="80px">
          <el-form-item label="退款金额">
            <el-input-number v-model="approveYuan" :min="0.01" :max="approving.amount / 100" :precision="2" />
            <span class="sub" style="margin-left: 8px">元</span>
            <div class="form-hint">默认全额。全额退款会收回这笔订单开通的有效期；部分退款不收回。原路退回。</div>
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="doApprove">确认退款</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.danger {
  color: var(--el-color-danger);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
}
.nowrap {
  white-space: nowrap;
}
.muted {
  color: var(--admin-muted);
}
/* 订单号 20 位，等宽小一号字，不换行 */
.refund-table .mono {
  font-size: 11px;
  color: var(--admin-ink);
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
.money {
  font-weight: 500;
}
.status {
  margin-top: 2px;
}
/* 原因可能很长：最多两行，允许换行计算，所以不会把列撑宽 */
.reason-cell {
  min-width: 90px;
}
.clamp2 {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.ops {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  white-space: nowrap;
}
.ops .el-button + .el-button {
  margin-left: 0;
}
.ops .muted-danger {
  color: var(--admin-muted);
}
.ops .muted-danger:hover {
  color: var(--el-color-danger);
}
.refund-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
