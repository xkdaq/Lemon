<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import * as api from '@/api/stats'
import LineChart from '@/components/LineChart.vue'
import AiStatsCard from './AiStatsCard.vue'
import CostStatsCard from './CostStatsCard.vue'

/**
 * 数据统计：成本（AI 解析、短信）、每日趋势（新增 / 活跃 / 做题人数 / 答题数）、新用户留存、AI 解析用量。
 * 活跃 = 当天用过用户端的登录用户；留存 = 注册后第 N 天仍活跃的比例。
 */
const days = ref(30)
const trend = ref<api.DayStat[]>([])
const retention = ref<api.Retention[]>([])
const loading = ref(false)

async function loadTrend() {
  loading.value = true
  try {
    trend.value = await api.getTrend(days.value)
  } finally {
    loading.value = false
  }
}
onMounted(async () => {
  await Promise.all([loadTrend(), api.getRetention(14).then((r) => (retention.value = r))])
})

const labels = computed(() => trend.value.map((d) => d.date))
const userSeries = computed(() => [
  { name: '新增用户', color: '#181a18', data: trend.value.map((d) => d.newUsers) },
  { name: '活跃用户', color: '#6f8c1d', data: trend.value.map((d) => d.activeUsers) },
  { name: '做题人数', color: '#b7791f', data: trend.value.map((d) => d.answerUsers) },
])
const rateSeries = computed(() => [{ name: '正确率', color: '#5e635e', data: trend.value.map((d) => d.correctRate) }])

/** 区间汇总 */
const summary = computed(() => {
  const t = trend.value
  const sum = (k: keyof api.DayStat) => t.reduce((a, d) => a + ((d[k] as number) || 0), 0)
  const n = t.length || 1
  return [
    { label: '新增用户', value: sum('newUsers') },
    { label: '日均活跃', value: Math.round(sum('activeUsers') / n) },
    { label: '答题数', value: sum('answerCount') },
    { label: '人均答题', value: sum('answerUsers') ? Math.round(sum('answerCount') / sum('answerUsers')) : 0 },
    { label: '激活码激活', value: sum('activations') },
    { label: '新增笔记', value: sum('newNotes') },
  ]
})

const tableRows = computed(() => [...trend.value].reverse())
const pct = (n: number | null, total: number) => (n == null ? '—' : total ? `${Math.round((n * 100) / total)}%` : '—')
</script>

<template>
  <div>
    <CostStatsCard />

    <div class="page-card" style="margin-top: 16px">
      <div class="head">
        <h4 class="section-title">每日趋势</h4>
        <el-radio-group v-model="days" size="small" @change="loadTrend">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
          <el-radio-button :value="90">近 90 天</el-radio-button>
        </el-radio-group>
      </div>
      <div class="tiles">
        <div v-for="s in summary" :key="s.label" class="tile">
          <div class="tile-value">{{ s.value.toLocaleString() }}</div>
          <div class="tile-label">{{ s.label }}</div>
        </div>
      </div>
      <div v-loading="loading" class="charts">
        <div class="chart-box"><LineChart :labels="labels" :series="userSeries" /></div>
        <div class="chart-box"><LineChart :labels="labels" :series="rateSeries" unit="%" :height="180" /></div>
      </div>
      <el-table :data="tableRows" border size="small" max-height="360" style="margin-top: 12px">
        <el-table-column prop="date" label="日期" width="110" />
        <el-table-column prop="newUsers" label="新增" />
        <el-table-column prop="activeUsers" label="活跃" />
        <el-table-column prop="answerUsers" label="做题人数" />
        <el-table-column prop="answerCount" label="答题数" />
        <el-table-column label="正确率">
          <template #default="{ row }">{{ (row as api.DayStat).correctRate == null ? '—' : `${(row as api.DayStat).correctRate}%` }}</template>
        </el-table-column>
        <el-table-column prop="activations" label="激活码激活" />
        <el-table-column prop="newNotes" label="新增笔记" />
      </el-table>
      <div class="hint">活跃：当天用过用户端的登录用户（2026-11-12 之前按注册、登录、答题记录估算）。</div>
    </div>

    <div class="page-card" style="margin-top: 16px">
      <h4 class="section-title">新用户留存（近 14 天注册）</h4>
      <el-table :data="retention" border size="small">
        <el-table-column prop="date" label="注册日期" width="120" />
        <el-table-column prop="newUsers" label="新增用户" />
        <el-table-column label="次日留存">
          <template #default="{ row }">{{ pct((row as api.Retention).d1, (row as api.Retention).newUsers) }}</template>
        </el-table-column>
        <el-table-column label="3 日留存">
          <template #default="{ row }">{{ pct((row as api.Retention).d3, (row as api.Retention).newUsers) }}</template>
        </el-table-column>
        <el-table-column label="7 日留存">
          <template #default="{ row }">{{ pct((row as api.Retention).d7, (row as api.Retention).newUsers) }}</template>
        </el-table-column>
      </el-table>
      <div class="hint">N 日留存：注册后第 N 天又打开过的人数占比；还没到那一天显示「—」。</div>
    </div>

    <AiStatsCard style="margin-top: 16px" />
  </div>
</template>

<style scoped>
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.section-title {
  margin: 0;
}
.tiles {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.tile {
  background: var(--admin-hover);
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 12px 16px;
}
.tile-value {
  font-size: 22px;
  font-weight: 650;
  color: var(--admin-ink);
  font-variant-numeric: tabular-nums;
}
.tile-label {
  margin-top: 2px;
  color: var(--admin-secondary);
  font-size: 12px;
}
.charts {
  display: grid;
  gap: 16px;
}
.chart-box {
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 14px 16px;
  background: var(--admin-surface);
}
.hint {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
