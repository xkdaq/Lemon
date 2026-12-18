<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/dist'
import { yuan } from '@/api/pay'
import { refreshBadges } from '@/utils/menuBadges'

/**
 * 提现审核：分销用户申请提现后，管理员线下转账（微信转账 / 扫收款码 / 支付宝），转完点「标记已打款」；
 * 不能打款的点「拒绝」并写理由（用户能看到），金额回到他的余额。打款前请核对收款人实名。
 */
const router = useRouter()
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

const R = (r: unknown) => r as api.Withdrawal
const day = (t: string) => t.slice(0, 10)
const hm = (t: string) => t.slice(11, 16)
const userTitle = (u: NonNullable<api.Withdrawal['user']>) =>
  `${u.nickname ?? ''}（${u.username ?? ''}）${u.phone ? ' ' + u.phone : ''} · ID ${u.id}`
const openUser = (id: number) => router.push({ name: 'appUserDetail', params: { id } })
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

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="list" table-layout="auto" class="wd-table">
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
      <el-table-column label="金额 / 状态">
        <template #default="{ row: r }">
          <div class="status-cell">
            <div class="nowrap"><b>¥{{ yuan(R(r).amount) }}</b></div>
            <div class="sub" title="申请人当前余额">余额 <span class="nowrap" :class="{ danger: R(r).balance < 0 }">¥{{ yuan(R(r).balance) }}</span></div>
            <el-tag :type="api.WITHDRAW_STATUS[R(r).status]?.type" size="small" class="status">{{ api.WITHDRAW_STATUS[R(r).status]?.label }}</el-tag>
            <div v-if="R(r).transferNote" class="sub clamp2" :title="R(r).transferNote!">{{ R(r).transferNote }}</div>
            <div v-if="R(r).rejectReason" class="sub clamp2" :title="R(r).rejectReason!">{{ R(r).rejectReason }}</div>
            <div v-if="R(r).adminName" class="sub" :title="R(r).reviewedAt ?? ''">
              {{ R(r).adminName }} · <span class="nowrap">{{ R(r).reviewedAt?.slice(5, 16) }}</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="收款信息">
        <template #default="{ row: r }">
          <div class="payee">
            <el-image v-if="R(r).qrcodeUrl" :src="R(r).qrcodeUrl!" :preview-src-list="[R(r).qrcodeUrl!]"
                      preview-teleported fit="cover" class="qr" />
            <div class="payee-info">
              <el-tag size="small" :type="R(r).method === 2 ? 'primary' : 'success'">{{ api.methodText(R(r).method) }}</el-tag>
              <div class="account link" title="点击复制" @click="copy(R(r).account)">{{ R(r).account }}</div>
              <div v-if="R(r).realName" class="sub">实名：{{ R(r).realName }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="142" align="right">
        <template #default="{ row: r }">
          <div v-if="R(r).status === 0" class="ops">
            <el-button link type="primary" @click.stop="openPaid(R(r))">标记已打款</el-button>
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
.link:hover {
  color: var(--el-color-primary);
}
.nowrap {
  white-space: nowrap;
}
.muted {
  color: var(--admin-muted);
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
/* 打款备注 / 拒绝理由可能很长：最多两行，允许换行计算，所以不会把列撑宽 */
.status-cell {
  min-width: 100px;
}
.status {
  margin: 2px 0;
}
.clamp2 {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.payee {
  display: flex;
  align-items: center;
  gap: 8px;
}
.qr {
  width: 40px;
  height: 40px;
  border-radius: 4px;
  flex-shrink: 0;
}
/* 账号可能很长（邮箱 / 微信号）：允许断行，不把列撑宽 */
.payee-info {
  min-width: 110px;
}
.account {
  margin-top: 2px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  word-break: break-all;
  line-height: 1.5;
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
.wd-table :deep(td.el-table__cell) {
  padding: 10px 0;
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
