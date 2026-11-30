<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/pay'
import { refreshPendingRefunds } from '@/utils/pendingRefunds'

/**
 * 退款申请：用户在「我的订单」里申请（支付后 N 天内，系统参数 app.refund_days）。
 * 同意后调微信原路退款，全额退款会收回该订单开通的有效期；拒绝要填理由，用户能看到。
 */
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
  refreshPendingRefunds()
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

    <el-table v-loading="loading" :data="list" border>
      <el-table-column label="申请时间" width="160">
        <template #default="{ row }">{{ (row as api.Refund).createdAt }}</template>
      </el-table-column>
      <el-table-column label="用户" min-width="150">
        <template #default="{ row }">
          <template v-if="(row as api.Refund).user">
            <div>{{ (row as api.Refund).user!.nickname }}（{{ (row as api.Refund).user!.username }}）</div>
            <div class="sub">{{ (row as api.Refund).user!.phone }}</div>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="订单" min-width="190">
        <template #default="{ row }">
          <div class="mono">{{ (row as api.Refund).orderNo }}</div>
          <div class="sub">{{ (row as api.Refund).moduleName }} · {{ (row as api.Refund).planName }} · 支付于 {{ (row as api.Refund).paidAt }}</div>
        </template>
      </el-table-column>
      <el-table-column label="金额" width="110">
        <template #default="{ row }">
          ¥{{ api.yuan((row as api.Refund).amount) }}
          <div class="sub">实付 ¥{{ api.yuan((row as api.Refund).orderAmount) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="来源 / 原因" min-width="180">
        <template #default="{ row }">
          <div class="sub">{{ api.REFUND_SOURCE[(row as api.Refund).source] }}</div>
          <div>{{ (row as api.Refund).reason }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="150">
        <template #default="{ row }">
          <el-tag :type="api.REFUND_STATUS[(row as api.Refund).status]?.type" size="small">{{ api.REFUND_STATUS[(row as api.Refund).status]?.label }}</el-tag>
          <div v-if="(row as api.Refund).rejectReason" class="sub">{{ (row as api.Refund).rejectReason }}</div>
          <div v-if="(row as api.Refund).failReason" class="sub danger">{{ (row as api.Refund).failReason }}</div>
          <div v-if="(row as api.Refund).adminName" class="sub">{{ (row as api.Refund).adminName }} · {{ (row as api.Refund).reviewedAt }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <template v-if="(row as api.Refund).status === 0">
            <el-button link type="danger" @click="openApprove(row as api.Refund)">同意</el-button>
            <el-button link type="primary" @click="reject(row as api.Refund)">拒绝</el-button>
          </template>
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
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
