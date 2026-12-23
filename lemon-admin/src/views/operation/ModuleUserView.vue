<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as api from '@/api/access'
import { pageAppUsers, type AppUser } from '@/api/operation'
import UserAccessDrawer from './UserAccessDrawer.vue'

/**
 * 模块用户：每个模块开通了哪些用户、怎么开通的（激活码 / 后台开通 / 老系统赠送 / 注册赠送 / 购买）、激活时间、到期时间。
 * 点一行（或「详情」）打开用户的模块权限，可以看全部变更记录、延长或取消；点用户名进用户详情。
 */
const router = useRouter()
const stats = ref<api.ModuleStat[]>([])
const tab = ref('all')
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: '',
  status: undefined as number | undefined,
  source: undefined as number | undefined,
  activated: null as [string, string] | null,
  orderBy: 'lastAt' as api.ModuleUserQuery['orderBy'],
  order: 'desc' as api.ModuleUserQuery['order'],
})
const list = ref<api.ModuleUser[]>([])
const total = ref(0)
const loading = ref(false)

const STATUS = [
  { value: 1, label: '有效' },
  { value: 2, label: '7 天内到期' },
  { value: 3, label: '已过期' },
]
const SOURCE: Record<number, string> = { 1: '激活码', 2: '后台开通', 4: '老系统赠送', 5: '注册赠送', 6: '购买' }

const moduleId = computed(() => (tab.value === 'all' ? undefined : Number(tab.value)))
const current = computed(() => {
  const s = moduleId.value ? stats.value.filter((m) => m.moduleId === moduleId.value) : stats.value
  return s.reduce((a, m) => ({ active: a.active + m.active, expiring: a.expiring + m.expiring, expired: a.expired + m.expired }), {
    active: 0,
    expiring: 0,
    expired: 0,
  })
})

function filters() {
  return {
    keyword: query.keyword.trim() || undefined,
    moduleId: moduleId.value,
    status: query.status,
    source: query.source,
    activatedFrom: query.activated?.[0],
    activatedTo: query.activated?.[1],
    orderBy: query.orderBy,
    order: query.order,
  }
}

async function load() {
  loading.value = true
  try {
    const res = await api.pageModuleUsers({ pageNum: query.pageNum, pageSize: query.pageSize, ...filters() })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  stats.value = await api.moduleUserStats()
}

function search() {
  query.pageNum = 1
  load()
}

function pickStatus(s: number) {
  query.status = query.status === s ? undefined : s
  search()
}

const SORT_KEYS: Record<string, api.ModuleUserQuery['orderBy']> = { lastAt: 'lastAt', expireAt: 'expireAt', firstAt: 'createdAt' }
function onSort({ prop, order }: { prop: string | null; order: string | null }) {
  if (!order) {
    query.orderBy = 'lastAt'
    query.order = 'desc'
  } else {
    query.orderBy = (prop && SORT_KEYS[prop]) || 'lastAt'
    query.order = order === 'ascending' ? 'asc' : 'desc'
  }
  search()
}

onMounted(() => {
  loadStats()
  load()
})

const exportCsv = () => api.exportModuleUsers(filters())

const accessUserId = ref<number | null>(null)
/** 从「开通用户」进来时，打开权限抽屉后直接弹出这个模块的开通框 */
const grantModuleId = ref<number | undefined>()
function closeDrawer() {
  accessUserId.value = null
  grantModuleId.value = undefined
  loadStats()
  load()
}
function openAccess(userId: number) {
  grantModuleId.value = undefined
  accessUserId.value = userId
}

// ---------- 开通用户：按手机号 / 用户名 / 昵称 / 用户 ID 找到用户，打开模块权限并弹出开通框 ----------
const pickVisible = ref(false)
const pickKeyword = ref('')
const pickList = ref<AppUser[]>([])
const pickLoading = ref(false)
const pickSearched = ref(false)
function openPick() {
  pickKeyword.value = ''
  pickList.value = []
  pickSearched.value = false
  pickVisible.value = true
}
async function searchPick() {
  const kw = pickKeyword.value.trim()
  if (!kw) return
  pickLoading.value = true
  try {
    pickList.value = (await pageAppUsers({ pageNum: 1, pageSize: 10, keyword: kw })).list
    pickSearched.value = true
  } finally {
    pickLoading.value = false
  }
}
function pickUser(u: AppUser) {
  pickVisible.value = false
  grantModuleId.value = moduleId.value
  accessUserId.value = u.id
}

/** 到期列第二行：剩几天（快到期橙色）/ 已过期（灰色） */
function remain(r: api.ModuleUser): { text: string; cls: string } {
  if (!r.active) return { text: '已过期', cls: 'expired' }
  const d = r.remainDays ?? 0
  return { text: `剩 ${d} 天`, cls: d <= 7 ? 'soon' : 'ok' }
}
const day = (s: string | null) => (s ? s.slice(0, 10) : '-')
const R = (r: unknown) => r as api.ModuleUser
const openUser = (r: api.ModuleUser) => router.push({ name: 'appUserDetail', params: { id: r.userId } })
</script>

<template>
  <div class="page-card">
    <el-tabs v-model="tab" @tab-change="search">
      <el-tab-pane name="all" label="全部" />
      <el-tab-pane v-for="m in stats" :key="m.moduleId" :name="String(m.moduleId)" :label="`${m.moduleName} ${m.active}`" />
    </el-tabs>

    <div class="summary">
      <span class="stat" :class="{ on: query.status === 1 }" @click="pickStatus(1)">有效 <b>{{ current.active }}</b></span>
      <span class="stat" :class="{ on: query.status === 2 }" @click="pickStatus(2)">7 天内到期 <b class="warn">{{ current.expiring }}</b></span>
      <span class="stat" :class="{ on: query.status === 3 }" @click="pickStatus(3)">已过期 <b class="muted">{{ current.expired }}</b></span>
    </div>

    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="手机号 / 用户名 / 昵称 / 激活码" clearable style="width: 240px" @keyup.enter="search" @clear="search" />
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 130px" @change="search">
        <el-option v-for="s in STATUS" :key="s.value" :label="s.label" :value="s.value" />
      </el-select>
      <el-select v-model="query.source" placeholder="全部开通方式" clearable style="width: 140px" @change="search">
        <el-option v-for="(label, k) in SOURCE" :key="k" :label="label" :value="Number(k)" />
      </el-select>
      <el-date-picker
        v-model="query.activated"
        type="daterange"
        value-format="YYYY-MM-DD"
        start-placeholder="激活开始日期"
        end-placeholder="激活结束日期"
        style="width: 260px"
        @change="search"
      />
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="spacer" />
      <el-button icon="Download" @click="exportCsv">导出</el-button>
      <el-button type="primary" icon="Plus" @click="openPick">开通用户</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="mu-table"
      row-class-name="clickable"
      :default-sort="{ prop: 'lastAt', order: 'descending' }"
      @sort-change="onSort"
      @row-click="(r: unknown) => openAccess(R(r).userId)"
    >
      <el-table-column label="用户" min-width="170">
        <template #default="{ row: r }">
          <div class="user" :title="`${R(r).nickname ?? ''}（${R(r).username ?? ''}）${R(r).phone ? ' ' + R(r).phone : ''}`">
            <el-avatar :size="30" class="avatar">{{ (R(r).nickname || R(r).username || '?').slice(0, 1) }}</el-avatar>
            <div class="who">
              <a class="name" @click.stop="openUser(R(r))">{{ R(r).nickname || R(r).username || '-' }}</a>
              <div class="sub">{{ R(r).phone || R(r).username }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column v-if="!moduleId" prop="moduleName" label="模块" min-width="64" />
      <el-table-column prop="expireAt" label="到期" min-width="98" sortable="custom">
        <template #default="{ row: r }">
          <div class="nowrap" :title="R(r).expireAt">{{ day(R(r).expireAt) }}</div>
          <div class="sub nowrap" :class="remain(R(r)).cls">{{ remain(R(r)).text }}</div>
        </template>
      </el-table-column>
      <el-table-column label="开通方式" min-width="92">
        <template #default="{ row: r }">
          <div class="nowrap">{{ R(r).source ? SOURCE[R(r).source!] : '—' }}</div>
          <div v-if="R(r).code" class="sub mono nowrap">{{ R(r).code }}</div>
          <div v-else-if="R(r).adminName" class="sub nowrap">{{ R(r).adminName }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="lastAt" label="激活" min-width="96" sortable="custom">
        <template #default="{ row: r }">
          <span class="nowrap" :title="R(r).lastAt ?? ''">{{ day(R(r).lastAt) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="firstAt" label="首次开通" min-width="100" sortable="custom">
        <template #default="{ row: r }">
          <div class="nowrap" :title="R(r).firstAt">{{ day(R(r).firstAt) }}</div>
          <div class="sub nowrap">共 {{ R(r).grantCount }} 次</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="58" align="right">
        <template #default="{ row: r }">
          <el-button link type="primary" @click.stop="openAccess(R(r).userId)">详情</el-button>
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

    <UserAccessDrawer :user-id="accessUserId" :grant-module-id="grantModuleId" @close="closeDrawer" />

    <el-dialog v-model="pickVisible" title="开通用户" width="520px">
      <div class="pick-bar">
        <el-input v-model="pickKeyword" placeholder="手机号 / 用户名 / 昵称 / 用户 ID" clearable @keyup.enter="searchPick" />
        <el-button type="primary" :loading="pickLoading" @click="searchPick">查找</el-button>
      </div>
      <div class="sub pick-hint">
        找到用户后点「选择」，打开这个用户的模块权限{{ moduleId ? `并直接开通「${stats.find((m) => m.moduleId === moduleId)?.moduleName ?? ''}」` : '，再点要开通的模块' }}。
      </div>
      <el-table v-if="pickSearched" :data="pickList" size="small" empty-text="没有找到这个用户" class="pick-table">
        <el-table-column label="用户">
          <template #default="{ row }">
            {{ (row as AppUser).nickname || (row as AppUser).username || '-' }}
            <span class="sub">#{{ (row as AppUser).id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="手机号 / 用户名">
          <template #default="{ row }">
            <div>{{ (row as AppUser).phone || '-' }}</div>
            <div class="sub">{{ (row as AppUser).username }}</div>
          </template>
        </el-table-column>
        <el-table-column width="70" align="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="pickUser(row as AppUser)">选择</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.pick-bar {
  display: flex;
  gap: 8px;
}
.pick-hint {
  margin: 8px 0 4px;
}
.pick-table {
  margin-top: 8px;
}
.summary {
  display: flex;
  gap: 24px;
  margin-bottom: 14px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.stat {
  cursor: pointer;
  padding: 2px 0;
  border-bottom: 2px solid transparent;
}
.stat.on {
  border-bottom-color: var(--el-color-primary);
}
.stat b {
  font-size: 16px;
  margin-left: 4px;
  color: var(--el-color-success);
}
.stat b.warn {
  color: var(--el-color-warning);
}
.stat b.muted {
  color: var(--el-text-color-secondary);
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sub.ok {
  color: var(--el-color-success);
}
.sub.soon {
  color: var(--el-color-warning);
}
.sub.expired {
  color: var(--admin-muted);
}
.nowrap {
  white-space: nowrap;
}
.user {
  display: flex;
  align-items: center;
  gap: 10px;
}
.avatar {
  flex: none;
  background: var(--admin-subtle);
  color: var(--admin-secondary);
  font-size: 13px;
}
.who {
  min-width: 0;
}
.who .name {
  display: block;
  font-weight: 500;
  color: var(--admin-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  cursor: pointer;
}
.who .name:hover {
  color: var(--el-color-primary);
  text-decoration: underline;
}
.who .sub {
  white-space: nowrap;
}
.mu-table :deep(.clickable) {
  cursor: pointer;
}
.mu-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.mono {
  font-family: ui-monospace, Menlo, monospace;
  font-size: 11px;
}
</style>
