<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getDashboard, type Dashboard } from '@/api/operation'
import { useUserStore } from '@/stores/user'
import { useRouter } from 'vue-router'

const userStore = useUserStore()
const router = useRouter()
const data = ref<Dashboard>()

onMounted(async () => {
  data.value = await getDashboard()
})

const tiles = [
  { key: 'userTotal', label: '注册用户', icon: 'User' },
  { key: 'userToday', label: '今日新增', icon: 'Plus' },
  { key: 'activeToday', label: '今日活跃', icon: 'Lightning' },
  { key: 'answerToday', label: '今日答题', icon: 'EditPen' },
  { key: 'questionTotal', label: '上架题目', icon: 'Collection' },
  { key: 'draftTotal', label: '下架题目', icon: 'Document' },
  { key: 'riskPending', label: '待处理告警', icon: 'Warning' },
] as const

/** 有待处理的风险告警时标红，点击进入「风险告警」（仅超级管理员可见该页面） */
const isRisk = (key: string) => key === 'riskPending' && (data.value?.riskPending ?? 0) > 0
function onTile(key: string) {
  if (key === 'riskPending' && userStore.isSuperAdmin) router.push('/operation/risk-alerts')
}
</script>

<template>
  <div>
    <div class="page-card">
      <h3 class="welcome">欢迎回来，{{ userStore.info?.nickname ?? '管理员' }}</h3>
      <div class="tiles">
        <div v-for="t in tiles" :key="t.key" class="tile" :class="{ risk: isRisk(t.key), link: t.key === 'riskPending' && userStore.isSuperAdmin }" @click="onTile(t.key)">
          <div class="tile-head">
            <span class="tile-label">{{ t.label }}</span>
            <el-icon class="tile-icon"><component :is="t.icon" /></el-icon>
          </div>
          <div v-if="data" class="tile-value">{{ data[t.key].toLocaleString() }}</div>
          <div v-else class="tile-value skeleton" />
        </div>
      </div>
    </div>

    <div class="page-card" style="margin-top: 16px">
      <h4 class="section-title">各模块内容</h4>
      <el-table v-loading="!data" :data="data?.modules ?? []">
        <el-table-column prop="name" label="模块" min-width="180">
          <template #default="{ row }">
            <div class="module-cell">
              <span class="module-badge">{{ (row.name || '模').slice(0, 1) }}</span>
              <span class="module-name">{{ row.name }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="bankCount" label="题库数" width="140">
          <template #default="{ row }">
            <span class="num">{{ row.bankCount.toLocaleString() }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="questionCount" label="上架题目数" width="160">
          <template #default="{ row }">
            <span class="num">{{ row.questionCount.toLocaleString() }}</span>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<style scoped>
.welcome {
  margin: 0 0 18px;
  font-size: 18px;
  font-weight: 650;
  color: var(--admin-ink);
  letter-spacing: -0.2px;
}
.tiles {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 12px;
}
.tile {
  padding: 16px 18px;
  border: 1px solid var(--admin-border);
  border-radius: 12px;
  background: var(--admin-surface);
  transition: border-color 0.15s, box-shadow 0.15s, background 0.15s;
}
.tile:hover {
  border-color: var(--admin-border-strong);
}
.tile.link {
  cursor: pointer;
}
.tile.link:hover {
  border-color: var(--el-color-danger-light-5);
  box-shadow: 0 4px 12px rgba(197, 82, 59, 0.08);
}
.tile.risk {
  border-color: var(--el-color-danger-light-7);
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
}
.tile.risk .tile-label,
.tile.risk .tile-icon {
  color: var(--el-color-danger);
}
.tile-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.tile-icon {
  color: var(--admin-muted);
  font-size: 15px;
}
.tile-value {
  margin-top: 10px;
  font-size: 26px;
  font-weight: 650;
  line-height: 32px;
  letter-spacing: -0.4px;
  font-variant-numeric: tabular-nums;
}
.tile-value.skeleton {
  width: 60%;
  height: 24px;
  margin-top: 14px;
  border-radius: 6px;
  background: linear-gradient(90deg, #eff1ee 25%, #e5e8e4 50%, #eff1ee 75%);
  background-size: 200% 100%;
  animation: shimmer 1.2s infinite;
}
@keyframes shimmer {
  to {
    background-position: -200% 0;
  }
}
.tile-label {
  color: var(--admin-secondary);
  font-size: 12.5px;
}
.section-title {
  margin: 0 0 14px;
  font-size: 15px;
  font-weight: 600;
  color: var(--admin-ink);
}
.module-cell {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}
.module-badge {
  display: inline-grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: var(--admin-subtle);
  color: var(--admin-ink);
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}
.module-name {
  font-weight: 500;
  color: var(--admin-ink);
}
.num {
  font-variant-numeric: tabular-nums;
}
</style>
