<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import { useMiniApps } from '@/api/miniApp'

/** 用户列表：只放一眼要看的列，其余（模块权限、改密码、登录记录、订单等）在用户详情里 */
const router = useRouter()
const query = reactive({ pageNum: 1, pageSize: 20, keyword: '', status: undefined as number | undefined, registerAppId: undefined as number | undefined })
const apps = useMiniApps()
const list = ref<api.AppUser[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageAppUsers({ ...query, keyword: query.keyword.trim() || undefined })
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

onMounted(load)

const fromLabel: Record<number, string> = { 1: '网页端', 2: '小程序' }
/** 端的名称（小程序管理里的名称）；没有记录时退回老的「网页端 / 小程序」 */
function appName(id: number | null, fallbackFrom?: number) {
  if (id != null) return apps.value.find((a) => a.id === id)?.name ?? `#${id}`
  return fallbackFrom != null ? (fromLabel[fallbackFrom] ?? '-') : '-'
}

const openDetail = (u: api.AppUser) => router.push({ name: 'appUserDetail', params: { id: u.id } })

async function toggle(u: api.AppUser) {
  const disable = u.status === 1
  if (disable) {
    await ElMessageBox.confirm(`禁用后「${u.nickname ?? u.username}」会被立即下线且无法登录，确定吗？`, '提示', { type: 'warning' })
  }
  await api.updateAppUserStatus(u.id, disable ? 0 : 1)
  ElMessage.success(disable ? '已禁用' : '已启用')
  load()
}

const row = (r: unknown) => r as api.AppUser
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="手机号 / 用户名 / 昵称 / ID" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 110px" @change="search">
        <el-option label="正常" :value="1" />
        <el-option label="禁用" :value="0" />
      </el-select>
      <el-select v-model="query.registerAppId" placeholder="全部来源" clearable style="width: 150px" @change="search">
        <el-option v-for="a in apps" :key="a.id" :label="a.name" :value="a.id" />
        <el-option label="不知道（老系统导入等）" :value="0" />
      </el-select>
      <el-button icon="Search" @click="search">查询</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满（不依赖表格脚本重新计算列宽） -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      row-class-name="clickable"
      class="user-table"
      @row-click="(r: unknown) => openDetail(row(r))"
    >
      <el-table-column label="用户" min-width="170">
        <template #default="{ row: r }">
          <div class="user">
            <el-avatar :size="32" :src="row(r).avatar || undefined" class="avatar">
              {{ (row(r).nickname || row(r).username || '?').slice(0, 1) }}
            </el-avatar>
            <div class="who">
              <div class="name">
                <span>{{ row(r).nickname || row(r).username || '-' }}</span>
                <el-tag v-if="row(r).status !== 1" type="danger" size="small">禁用</el-tag>
              </div>
              <div class="sub">{{ row(r).username }} · #{{ row(r).id }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" min-width="112" />
      <el-table-column label="来源" min-width="96">
        <template #default="{ row: r }">
          <div>{{ appName(row(r).registerAppId, row(r).registerFrom) }}</div>
          <div v-if="row(r).lastAppId != null && row(r).lastAppId !== row(r).registerAppId" class="sub">
            最近：{{ appName(row(r).lastAppId) }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="注册" min-width="100">
        <template #default="{ row: r }">
          <span class="nowrap" :title="row(r).createdAt">{{ row(r).createdAt?.slice(0, 10) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="最近登录" min-width="84">
        <template #default="{ row: r }">
          <span class="nowrap" :title="row(r).lastLoginAt ?? ''">{{ api.relTime(row(r).lastLoginAt) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="96" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click.stop="openDetail(row(r))">详情</el-button>
            <el-button link :class="row(r).status === 1 ? 'muted-danger' : ''" :type="row(r).status === 1 ? undefined : 'primary'" @click.stop="toggle(row(r))">
              {{ row(r).status === 1 ? '禁用' : '启用' }}
            </el-button>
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
  </div>
</template>

<style scoped>
.user {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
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
.name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
  white-space: nowrap;
}
.name span {
  overflow: hidden;
  text-overflow: ellipsis;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
:deep(.clickable) {
  cursor: pointer;
}
.nowrap {
  white-space: nowrap;
}
.ops {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  white-space: nowrap;
}
.ops .muted-danger {
  color: var(--admin-muted);
}
.ops .muted-danger:hover {
  color: var(--el-color-danger);
}
.user-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.ops .el-button + .el-button {
  margin-left: 0;
}
</style>
