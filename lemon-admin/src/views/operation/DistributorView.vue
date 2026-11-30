<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/dist'
import { pageAppUsers, type AppUser } from '@/api/operation'
import { yuan } from '@/api/pay'

/**
 * 分销管理（一级分销）：把用户设为分销用户并给分成比例。通过他的分享卡片 / 小程序码 / 邀请链接注册的新用户，
 * 以后在小程序购买都按实付金额 × 比例给他分成；改比例只影响以后的订单，停用后不再分成、看不到分销中心。
 */
const route = useRoute()
const query = reactive({ pageNum: 1, pageSize: 20, keyword: '', status: undefined as number | undefined })
const list = ref<api.Distributor[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageDistributors({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      keyword: query.keyword.trim() || undefined,
      status: query.status,
    })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}
function search() {
  query.pageNum = 1
  load()
}

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

// ---- 新增 ----
const addVisible = ref(false)
const userKeyword = ref('')
const userOptions = ref<AppUser[]>([])
const searching = ref(false)
const addForm = reactive({ userId: undefined as number | undefined, ratio: 30, remark: '' })
const saving = ref(false)

function openAdd(keyword = '', userId?: number) {
  userKeyword.value = keyword
  userOptions.value = []
  Object.assign(addForm, { userId, ratio: 30, remark: '' })
  addVisible.value = true
  if (keyword) searchUsers()
}

async function searchUsers() {
  const kw = userKeyword.value.trim()
  if (!kw) return
  searching.value = true
  try {
    userOptions.value = (await pageAppUsers({ pageNum: 1, pageSize: 10, keyword: kw })).list
    if (userOptions.value.length === 1) addForm.userId = userOptions.value[0].id
  } finally {
    searching.value = false
  }
}

async function saveAdd() {
  if (!addForm.userId) return ElMessage.warning('请先搜索并选择用户')
  saving.value = true
  try {
    await api.createDistributor({ userId: addForm.userId, ratio: addForm.ratio, remark: addForm.remark.trim() || undefined })
    ElMessage.success('已设为分销用户')
    addVisible.value = false
    search()
  } finally {
    saving.value = false
  }
}

// ---- 编辑 ----
const editVisible = ref(false)
const editing = ref<api.Distributor | null>(null)
const editForm = reactive({ ratio: 30, remark: '' })

function openEdit(d: api.Distributor) {
  editing.value = d
  Object.assign(editForm, { ratio: Number(d.ratio), remark: d.remark ?? '' })
  editVisible.value = true
}

async function saveEdit() {
  if (!editing.value) return
  await api.updateDistributor(editing.value.id, { ratio: editForm.ratio, remark: editForm.remark.trim() || null })
  ElMessage.success('已保存，新比例从以后的订单开始算')
  editVisible.value = false
  load()
}

async function toggle(d: api.Distributor) {
  const off = d.status === 1
  if (off) {
    await ElMessageBox.confirm('停用后他看不到分销中心，邀请的用户以后购买也不再分成；已有余额保留，重新启用后可以继续提现。确定停用吗？',
      '停用分销用户', { type: 'warning', confirmButtonText: '停用' })
  }
  await api.updateDistributor(d.id, { status: off ? 0 : 1, remark: d.remark })
  ElMessage.success(off ? '已停用' : '已启用')
  load()
}

// ---- 详情 ----
const detailVisible = ref(false)
const detail = ref<api.Distributor | null>(null)
const tab = ref('invitees')
const invitees = ref<api.Invitee[]>([])
const inviteeTotal = ref(0)
const inviteePage = ref(1)
const commissions = ref<api.Commission[]>([])
const commissionTotal = ref(0)
const commissionPage = ref(1)

async function openDetail(d: api.Distributor) {
  detail.value = d
  tab.value = 'invitees'
  detailVisible.value = true
  inviteePage.value = 1
  commissionPage.value = 1
  await Promise.all([loadInvitees(), loadCommissions()])
}
async function loadInvitees() {
  if (!detail.value) return
  const r = await api.distributorInvitees(detail.value.id, inviteePage.value)
  invitees.value = r.list
  inviteeTotal.value = r.total
}
async function loadCommissions() {
  if (!detail.value) return
  const r = await api.distributorCommissions(detail.value.id, commissionPage.value)
  commissions.value = r.list
  commissionTotal.value = r.total
}

onMounted(() => {
  load()
  // 从用户管理「设为分销」跳过来：?add=<userId>&kw=<手机号或用户名>
  const add = Number(route.query.add)
  if (add) openAdd(String(route.query.kw ?? ''), add)
})
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="手机号 / 用户名 / 邀请码" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 110px" @change="search">
        <el-option label="启用" :value="1" />
        <el-option label="停用" :value="0" />
      </el-select>
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="spacer" />
      <span class="sub">只做一级分销；提现在「提现审核」里处理</span>
      <el-button type="primary" icon="Plus" @click="openAdd()">新增分销用户</el-button>
    </div>

    <el-table v-loading="loading" :data="list" border>
      <el-table-column label="用户" min-width="160">
        <template #default="{ row }">
          <template v-if="(row as api.Distributor).user">
            <div>{{ (row as api.Distributor).user!.nickname }}（{{ (row as api.Distributor).user!.username }}）</div>
            <div class="sub">{{ (row as api.Distributor).user!.phone }}</div>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="邀请码" width="100">
        <template #default="{ row }">
          <span class="mono link" @click="copy((row as api.Distributor).inviteCode)">{{ (row as api.Distributor).inviteCode }}</span>
        </template>
      </el-table-column>
      <el-table-column label="比例" width="80">
        <template #default="{ row }">{{ Number((row as api.Distributor).ratio) }}%</template>
      </el-table-column>
      <el-table-column label="状态" width="70">
        <template #default="{ row }">
          <el-tag :type="(row as api.Distributor).status === 1 ? 'success' : 'info'" size="small">{{ (row as api.Distributor).status === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="邀请 / 付费" width="100">
        <template #default="{ row }">{{ (row as api.Distributor).totals.invited }} / {{ (row as api.Distributor).totals.paidUsers }}</template>
      </el-table-column>
      <el-table-column label="累计分成" width="100">
        <template #default="{ row }">¥{{ yuan((row as api.Distributor).totals.commission) }}</template>
      </el-table-column>
      <el-table-column label="已提现" width="90">
        <template #default="{ row }">¥{{ yuan((row as api.Distributor).totals.withdrawn) }}</template>
      </el-table-column>
      <el-table-column label="余额" width="100">
        <template #default="{ row }">
          <span :class="{ danger: (row as api.Distributor).totals.balance < 0 }">¥{{ yuan((row as api.Distributor).totals.balance) }}</span>
          <div v-if="(row as api.Distributor).totals.reviewing > 0" class="sub">审核中 ¥{{ yuan((row as api.Distributor).totals.reviewing) }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip />
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row as api.Distributor)">详情</el-button>
          <el-button link type="primary" @click="openEdit(row as api.Distributor)">改比例</el-button>
          <el-button link :type="(row as api.Distributor).status === 1 ? 'danger' : 'primary'" @click="toggle(row as api.Distributor)">
            {{ (row as api.Distributor).status === 1 ? '停用' : '启用' }}
          </el-button>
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

    <!-- 新增 -->
    <el-dialog v-model="addVisible" title="新增分销用户" width="520px">
      <el-form label-width="80px">
        <el-form-item label="用户">
          <div class="user-search">
            <el-input v-model="userKeyword" placeholder="手机号或用户名" @keyup.enter="searchUsers" />
            <el-button :loading="searching" @click="searchUsers">搜索</el-button>
          </div>
          <el-radio-group v-if="userOptions.length" v-model="addForm.userId" class="user-options">
            <el-radio v-for="u in userOptions" :key="u.id" :value="u.id">{{ u.nickname }}（{{ u.username }}）{{ u.phone }}</el-radio>
          </el-radio-group>
          <div v-else-if="userKeyword && !searching" class="form-hint">输入后按回车或点搜索</div>
        </el-form-item>
        <el-form-item label="分成比例">
          <el-input-number v-model="addForm.ratio" :min="0.01" :max="100" :precision="2" :step="5" />
          <span class="sub" style="margin-left: 8px">%</span>
          <div class="form-hint">按被邀请用户的实付金额计算，分到分（向下取整）；比如实付 19.9 元、30% 分成 5.97 元</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="addForm.remark" maxlength="255" placeholder="选填，如合作方式" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveAdd">设为分销用户</el-button>
      </template>
    </el-dialog>

    <!-- 编辑 -->
    <el-dialog v-model="editVisible" title="修改分销用户" width="440px">
      <el-form label-width="80px">
        <el-form-item label="分成比例">
          <el-input-number v-model="editForm.ratio" :min="0.01" :max="100" :precision="2" :step="5" />
          <span class="sub" style="margin-left: 8px">%</span>
          <div class="form-hint">只影响以后的订单，已有分成不变</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editForm.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-drawer v-model="detailVisible" :title="`分销详情 · ${detail?.user?.nickname ?? ''}`" size="720px">
      <template v-if="detail">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="邀请码"><span class="mono">{{ detail.inviteCode }}</span></el-descriptions-item>
          <el-descriptions-item label="比例">{{ Number(detail.ratio) }}%</el-descriptions-item>
          <el-descriptions-item label="状态">{{ detail.status === 1 ? '启用' : '停用' }}</el-descriptions-item>
          <el-descriptions-item label="邀请 / 付费">{{ detail.totals.invited }} / {{ detail.totals.paidUsers }}</el-descriptions-item>
          <el-descriptions-item label="累计分成">¥{{ yuan(detail.totals.commission) }}</el-descriptions-item>
          <el-descriptions-item label="已提现">¥{{ yuan(detail.totals.withdrawn) }}</el-descriptions-item>
          <el-descriptions-item label="审核中">¥{{ yuan(detail.totals.reviewing) }}</el-descriptions-item>
          <el-descriptions-item label="余额" :span="2">
            <span :class="{ danger: detail.totals.balance < 0 }">¥{{ yuan(detail.totals.balance) }}</span>
            <span v-if="detail.totals.balance < 0" class="sub">（提现后又有订单退款，从以后的分成里扣）</span>
          </el-descriptions-item>
        </el-descriptions>
        <el-tabs v-model="tab" class="tabs">
          <el-tab-pane :label="`邀请的用户（${inviteeTotal}）`" name="invitees">
            <el-table :data="invitees" border size="small" empty-text="还没有邀请到用户">
              <el-table-column prop="name" label="用户" />
              <el-table-column prop="phone" label="手机号" width="130" />
              <el-table-column prop="invitedAt" label="注册时间" width="160" />
              <el-table-column label="带来分成" width="100">
                <template #default="{ row }">{{ (row as api.Invitee).paid ? `¥${yuan((row as api.Invitee).commission)}` : '未付费' }}</template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="inviteePage" :total="inviteeTotal" :page-size="20" layout="prev, pager, next" small class="mini-pager" @current-change="loadInvitees" />
          </el-tab-pane>
          <el-tab-pane :label="`分成记录（${commissionTotal}）`" name="commissions">
            <el-table :data="commissions" border size="small" empty-text="还没有分成">
              <el-table-column prop="createdAt" label="时间" width="160" />
              <el-table-column prop="buyerName" label="购买用户" />
              <el-table-column label="套餐" min-width="140">
                <template #default="{ row }">{{ (row as api.Commission).moduleName }} · {{ (row as api.Commission).planName }}</template>
              </el-table-column>
              <el-table-column label="实付 × 比例" width="120">
                <template #default="{ row }">¥{{ yuan((row as api.Commission).orderAmount) }} × {{ Number((row as api.Commission).ratio) }}%</template>
              </el-table-column>
              <el-table-column label="分成" width="110">
                <template #default="{ row }">
                  ¥{{ yuan((row as api.Commission).amount) }}
                  <div v-if="(row as api.Commission).reversedAmount > 0" class="sub danger">退款扣回 ¥{{ yuan((row as api.Commission).reversedAmount) }}</div>
                </template>
              </el-table-column>
            </el-table>
            <el-pagination v-model:current-page="commissionPage" :total="commissionTotal" :page-size="20" layout="prev, pager, next" small class="mini-pager" @current-change="loadCommissions" />
          </el-tab-pane>
        </el-tabs>
      </template>
    </el-drawer>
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
}
.link {
  cursor: pointer;
}
.user-search {
  display: flex;
  gap: 8px;
  width: 100%;
}
.user-options {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  margin-top: 8px;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tabs {
  margin-top: 16px;
}
.mini-pager {
  margin-top: 8px;
  justify-content: flex-end;
}
</style>
