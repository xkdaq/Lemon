<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import UserAccessDrawer from './UserAccessDrawer.vue'

/**
 * 风险告警（防偷题）：同一账号 1 小时 / 1 天内看过的不同题目数、1 小时内开练习次数超过阈值时生成。
 * 阈值在「系统参数」里调（risk.*）。只告警不拦截，确认偷题后在这里禁用账号。
 */
const TYPES: Record<api.RiskAlert['alertType'], string> = {
  hour_questions: '1 小时看题过多',
  day_questions: '1 天看题过多',
  hour_sessions: '1 小时开练习过多',
}
const query = reactive({ pageNum: 1, pageSize: 20, status: 0 as number | undefined, alertType: undefined as string | undefined })
const list = ref<api.RiskAlert[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageRiskAlerts({ ...query })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

function search() {
  query.pageNum = 1
  load()
}

async function handle(row: api.RiskAlert) {
  const { value } = await ElMessageBox.prompt('处理说明（选填），如：正常刷题 / 已禁用', '标记已处理', {
    inputPlaceholder: '处理说明',
    inputValidator: (v) => !v || v.length <= 255 || '最多 255 字',
  }).catch(() => ({ value: null as string | null }))
  if (value === null) return
  await api.handleRiskAlert(row.id, value ?? '')
  ElMessage.success('已处理')
  load()
}

async function disable(row: api.RiskAlert) {
  await ElMessageBox.confirm(`禁用后「${row.nickname ?? row.username}」会立即下线、不能再登录。确定禁用？`, '禁用账号', {
    type: 'warning',
    confirmButtonText: '禁用',
  })
  await api.updateAppUserStatus(row.userId, 0)
  await api.handleRiskAlert(row.id, '已禁用账号')
  ElMessage.success('已禁用并标记已处理')
  load()
}

const accessUserId = ref<number | null>(null)

const router = useRouter()
const R = (r: unknown) => r as api.RiskAlert
const openUser = (r: api.RiskAlert) => router.push({ name: 'appUserDetail', params: { id: r.userId } })
const userTip = (r: api.RiskAlert) => `${r.nickname ?? ''}（${r.username ?? ''}）${r.phone ? ' ' + r.phone : ''}`
/** 首次 / 最近时间：和告警日期同一天只显示时分，否则带上月日 */
const clock = (t: string, date: string) => (t.startsWith(date) ? t.slice(11, 16) : t.slice(5, 16))
const timeTip = (r: api.RiskAlert) => `首次 ${r.createdAt}\n最近 ${r.updatedAt}`
const short = (t: string | null) => (t ? t.slice(5, 16) : '')
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button :value="0">待处理</el-radio-button>
        <el-radio-button :value="1">已处理</el-radio-button>
        <el-radio-button :value="undefined">全部</el-radio-button>
      </el-radio-group>
      <el-select v-model="query.alertType" placeholder="全部类型" clearable style="width: 170px" @change="search">
        <el-option v-for="(label, k) in TYPES" :key="k" :label="label" :value="k" />
      </el-select>
      <el-button icon="Refresh" @click="load">刷新</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="list" table-layout="auto" class="risk-table">
      <el-table-column label="用户">
        <template #default="{ row: r }">
          <div class="who" :title="userTip(R(r))">
            <div class="name-line">
              <a class="name" @click="openUser(R(r))">{{ R(r).nickname || R(r).username || `ID ${R(r).userId}` }}</a>
              <el-tag v-if="R(r).userStatus === 0" type="info" size="small">已禁用</el-tag>
            </div>
            <div class="sub nowrap">{{ R(r).phone || R(r).username || `ID ${R(r).userId}` }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="告警">
        <template #default="{ row: r }">
          <div class="nowrap">{{ TYPES[R(r).alertType] }}</div>
          <div class="sub nowrap" title="数值 / 阈值"><b class="danger">{{ R(r).metric }}</b> / 阈值 {{ R(r).threshold }}</div>
        </template>
      </el-table-column>
      <el-table-column label="日期 / IP">
        <template #default="{ row: r }">
          <div class="nowrap" :title="timeTip(R(r))">{{ R(r).alertDate }}</div>
          <div class="sub nowrap" :title="timeTip(R(r))">
            {{ clock(R(r).createdAt, R(r).alertDate) }} ~ {{ clock(R(r).updatedAt, R(r).alertDate) }}
          </div>
          <div v-if="R(r).ip" class="sub clamp1" :title="`IP ${R(r).ip}`">{{ R(r).ip }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态">
        <template #default="{ row: r }">
          <div class="state">
            <el-tag v-if="R(r).status === 0" type="danger" size="small">待处理</el-tag>
            <template v-else>
              <el-tag type="success" size="small">已处理</el-tag>
              <div class="sub clamp1" :title="`${R(r).handledBy ?? ''} ${R(r).handledAt ?? ''}`">
                {{ R(r).handledBy }} {{ short(R(r).handledAt) }}
              </div>
              <div v-if="R(r).remark" class="sub clamp2" :title="R(r).remark ?? ''">{{ R(r).remark }}</div>
            </template>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="164" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click="accessUserId = R(r).userId">模块权限</el-button>
            <el-button v-if="R(r).status === 0" link type="primary" @click="handle(R(r))">处理</el-button>
            <el-button v-if="R(r).userStatus !== 0" link class="muted-danger" @click="disable(R(r))">禁用</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      layout="total, prev, pager, next"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
    />

    <UserAccessDrawer :user-id="accessUserId" @close="accessUserId = null" />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 14px;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.danger {
  color: var(--el-color-danger);
}
.nowrap {
  white-space: nowrap;
}
/* 多行省略：允许换行计算，所以不会把列撑宽 */
.clamp1,
.clamp2 {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.clamp1 {
  -webkit-line-clamp: 1;
}
.clamp2 {
  -webkit-line-clamp: 2;
}
.who {
  min-width: 0;
}
.name-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
}
.name {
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
.state {
  min-width: 110px;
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
.risk-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
