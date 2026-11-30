<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/dist'
import { yuan } from '@/api/pay'
import { refreshBadges } from '@/utils/menuBadges'

/**
 * 提现审核：分销用户申请提现后，管理员线下转账（微信转账 / 扫收款码 / 支付宝），转完点「标记已打款」；
 * 不能打款的点「拒绝」并写理由（用户能看到），金额回到他的余额。打款前请核对收款人实名。
 */
/** status = -1 表示全部 */
const query = reactive({ pageNum: 1, pageSize: 20, keyword: '', status: 0 })
const list = ref<api.Withdrawal[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageWithdrawals({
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

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

// ---- 标记已打款 ----
const paidVisible = ref(false)
const paying = ref<api.Withdrawal | null>(null)
const note = ref('')
const submitting = ref(false)

function openPaid(w: api.Withdrawal) {
  paying.value = w
  note.value = ''
  paidVisible.value = true
}

async function doPaid() {
  if (!paying.value) return
  submitting.value = true
  try {
    await api.markWithdrawalPaid(paying.value.id, note.value.trim() || undefined)
    ElMessage.success('已标记为已打款')
    paidVisible.value = false
    load()
  } finally {
    submitting.value = false
  }
}

async function reject(w: api.Withdrawal) {
  const { value } = await ElMessageBox.prompt('拒绝理由（用户能在提现记录里看到，金额会回到他的余额）', '拒绝提现', {
    inputPlaceholder: '如：收款账号和实名对不上，请核对后重新申请',
    inputValidator: (v) => (v && v.trim() ? true : '请填写拒绝理由'),
    confirmButtonText: '拒绝',
    inputType: 'textarea',
  })
  await api.rejectWithdrawal(w.id, value.trim())
  ElMessage.success('已拒绝')
  load()
}
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button :value="0">待审核</el-radio-button>
        <el-radio-button :value="1">已打款</el-radio-button>
        <el-radio-button :value="2">已拒绝</el-radio-button>
        <el-radio-button :value="-1">全部</el-radio-button>
      </el-radio-group>
      <el-input v-model="query.keyword" placeholder="手机号 / 用户名" clearable style="width: 200px" @keyup.enter="search" @clear="search" />
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="spacer" />
      <span class="sub">系统不会自动打款：线下转账后再点「标记已打款」</span>
    </div>

    <el-table v-loading="loading" :data="list" border>
      <el-table-column label="申请时间" width="160">
        <template #default="{ row }">{{ (row as api.Withdrawal).createdAt }}</template>
      </el-table-column>
      <el-table-column label="用户" min-width="150">
        <template #default="{ row }">
          <template v-if="(row as api.Withdrawal).user">
            <div>{{ (row as api.Withdrawal).user!.nickname }}（{{ (row as api.Withdrawal).user!.username }}）</div>
            <div class="sub">{{ (row as api.Withdrawal).user!.phone }}</div>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="金额" width="100">
        <template #default="{ row }"><b>¥{{ yuan((row as api.Withdrawal).amount) }}</b></template>
      </el-table-column>
      <el-table-column label="收款信息" min-width="220">
        <template #default="{ row }">
          <div class="payee">
            <el-image v-if="(row as api.Withdrawal).qrcodeUrl" :src="(row as api.Withdrawal).qrcodeUrl!" :preview-src-list="[(row as api.Withdrawal).qrcodeUrl!]"
                      preview-teleported fit="cover" class="qr" />
            <div>
              <el-tag size="small" :type="(row as api.Withdrawal).method === 2 ? 'primary' : 'success'">{{ api.methodText((row as api.Withdrawal).method) }}</el-tag>
              <span class="mono link" @click="copy((row as api.Withdrawal).account)">{{ (row as api.Withdrawal).account }}</span>
              <div v-if="(row as api.Withdrawal).realName" class="sub">实名：{{ (row as api.Withdrawal).realName }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="当前余额" width="100">
        <template #default="{ row }">
          <span :class="{ danger: (row as api.Withdrawal).balance < 0 }">¥{{ yuan((row as api.Withdrawal).balance) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" min-width="150">
        <template #default="{ row }">
          <el-tag :type="api.WITHDRAW_STATUS[(row as api.Withdrawal).status]?.type" size="small">{{ api.WITHDRAW_STATUS[(row as api.Withdrawal).status]?.label }}</el-tag>
          <div v-if="(row as api.Withdrawal).transferNote" class="sub">{{ (row as api.Withdrawal).transferNote }}</div>
          <div v-if="(row as api.Withdrawal).rejectReason" class="sub">{{ (row as api.Withdrawal).rejectReason }}</div>
          <div v-if="(row as api.Withdrawal).adminName" class="sub">{{ (row as api.Withdrawal).adminName }} · {{ (row as api.Withdrawal).reviewedAt }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <template v-if="(row as api.Withdrawal).status === 0">
            <el-button link type="primary" @click="openPaid(row as api.Withdrawal)">标记已打款</el-button>
            <el-button link type="danger" @click="reject(row as api.Withdrawal)">拒绝</el-button>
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

    <el-dialog v-model="paidVisible" title="标记已打款" width="460px">
      <template v-if="paying">
        <el-alert type="warning" :closable="false" show-icon class="mb"
                  title="请先在微信 / 支付宝里完成转账、核对收款人实名，再标记已打款；标记后不能撤回。" />
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="金额"><b>¥{{ yuan(paying.amount) }}</b></el-descriptions-item>
          <el-descriptions-item label="收款方式">{{ api.methodText(paying.method) }}</el-descriptions-item>
          <el-descriptions-item label="账号"><span class="mono">{{ paying.account }}</span></el-descriptions-item>
          <el-descriptions-item v-if="paying.realName" label="实名">{{ paying.realName }}</el-descriptions-item>
          <el-descriptions-item v-if="paying.qrcodeUrl" label="收款码">
            <el-image :src="paying.qrcodeUrl" :preview-src-list="[paying.qrcodeUrl]" preview-teleported fit="contain" class="qr-big" />
          </el-descriptions-item>
        </el-descriptions>
        <el-input v-model="note" maxlength="255" placeholder="备注（选填）：转账方式 / 单号，如「微信转账 4200001234…」" class="mt" />
      </template>
      <template #footer>
        <el-button @click="paidVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="doPaid">我已转账，标记已打款</el-button>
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
  margin-left: 6px;
}
.link {
  cursor: pointer;
}
.payee {
  display: flex;
  align-items: center;
  gap: 10px;
}
.qr {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  flex-shrink: 0;
}
.qr-big {
  width: 160px;
  height: 160px;
}
.mb {
  margin-bottom: 12px;
}
.mt {
  margin-top: 12px;
}
</style>
