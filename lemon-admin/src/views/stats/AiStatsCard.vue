<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import * as api from '@/api/ai'
import LineChart from '@/components/LineChart.vue'

/**
 * 数据统计 · AI 解析：查看次数、缓存命中、调用 DeepSeek 的次数、tokens 和费用。
 * 费用按系统参数里的单价估算（高峰价，空闲时段半价），以 DeepSeek 后台账单为准。
 */
const days = ref(30)
const stats = ref<api.AiStats>()
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    stats.value = await api.getAiStats(days.value)
  } finally {
    loading.value = false
  }
}
onMounted(load)

/** 金额：小于 1 元时多保留两位，免得都显示 0.00 */
function money(n: number | null | undefined) {
  const v = Number(n ?? 0)
  return `¥${v >= 1 || v === 0 ? v.toFixed(2) : v.toFixed(4)}`
}
const num = (n: number) => n.toLocaleString()

const list = computed(() => stats.value?.days ?? [])
const sum = (k: keyof api.AiDay) => list.value.reduce((a, d) => a + (Number(d[k]) || 0), 0)

const tiles = computed(() => {
  const s = stats.value
  if (!s) return []
  const views = sum('views')
  const cached = sum('cachedViews')
  return [
    { label: '今日费用', value: money(s.todayCost) },
    { label: '本月费用', value: money(s.monthCost) },
    { label: '累计费用', value: money(s.totalCost) },
    { label: `近 ${days.value} 天费用`, value: money(sum('cost')) },
    { label: '查看次数', value: num(views) },
    { label: '使用人数', value: num(s.periodUsers) },
    { label: '缓存命中率', value: views ? `${Math.round((cached * 100) / views)}%` : '—' },
    { label: '调用 DeepSeek', value: num(sum('calls')) },
    { label: '已生成题数', value: num(s.analysisCount) },
    { label: '开启的题库', value: num(s.bankCount) },
  ]
})

const labels = computed(() => list.value.map((d) => d.date))
const usageSeries = computed(() => [
  { name: '查看次数', color: '#181a18', data: list.value.map((d) => d.views) },
  { name: '调用 DeepSeek', color: '#b7791f', data: list.value.map((d) => d.calls) },
])
/** 折线图刻度是整数：每天费用都不到 5 元时按「分」画，免得贴着 0 */
const costSeries = computed(() => {
  const inFen = Math.max(0, ...list.value.map((d) => Number(d.cost))) < 5
  return [{
    name: inFen ? '费用（分）' : '费用（元）',
    color: '#c5523b',
    data: list.value.map((d) => Math.round(Number(d.cost) * (inFen ? 10000 : 100)) / 100),
  }]
})
const rows = computed(() => [...list.value].reverse())
</script>

<template>
  <div class="page-card">
    <div class="head">
      <h4 class="section-title">
        AI 解析
        <el-tag v-if="stats && !stats.enabled" type="warning" size="small">未配置 API Key，用户端不显示</el-tag>
        <el-tag v-else-if="stats" type="info" size="small">{{ stats.model }}</el-tag>
      </h4>
      <el-radio-group v-model="days" size="small" @change="load">
        <el-radio-button :value="7">近 7 天</el-radio-button>
        <el-radio-button :value="30">近 30 天</el-radio-button>
        <el-radio-button :value="90">近 90 天</el-radio-button>
      </el-radio-group>
    </div>
    <div v-loading="loading">
      <div class="tiles">
        <div v-for="t in tiles" :key="t.label" class="tile">
          <div class="tile-value">{{ t.value }}</div>
          <div class="tile-label">{{ t.label }}</div>
        </div>
      </div>
      <div v-if="stats && (stats.editedCount || stats.doubtCount)" class="muted" style="margin: -6px 0 12px">
        已生成的题里：人工修改过 {{ stats.editedCount }} 道，AI 认为答案存疑 {{ stats.doubtCount }} 道（在「内容 → AI 解析」里可以筛选核对）。
      </div>
      <div class="charts">
        <div class="chart-box"><LineChart :labels="labels" :series="usageSeries" :height="200" /></div>
        <div class="chart-box"><LineChart :labels="labels" :series="costSeries" :height="180" /></div>
      </div>
      <el-table :data="rows" border size="small" max-height="360" style="margin-top: 12px">
        <el-table-column prop="date" label="日期" width="110" />
        <el-table-column prop="views" label="查看次数" />
        <el-table-column prop="viewUsers" label="人数" />
        <el-table-column label="命中缓存">
          <template #default="{ row }">
            {{ (row as api.AiDay).cachedViews }}
            <span v-if="(row as api.AiDay).views" class="muted">
              （{{ Math.round(((row as api.AiDay).cachedViews * 100) / (row as api.AiDay).views) }}%）
            </span>
          </template>
        </el-table-column>
        <el-table-column label="调用 DeepSeek">
          <template #default="{ row }">
            {{ (row as api.AiDay).calls }}
            <span v-if="(row as api.AiDay).failed" class="danger">（失败 {{ (row as api.AiDay).failed }}）</span>
            <span v-if="(row as api.AiDay).adminCalls" class="muted">（后台 {{ (row as api.AiDay).adminCalls }}）</span>
          </template>
        </el-table-column>
        <el-table-column label="输入 tokens">
          <template #default="{ row }">{{ num((row as api.AiDay).inputTokens) }}</template>
        </el-table-column>
        <el-table-column label="输出 tokens">
          <template #default="{ row }">{{ num((row as api.AiDay).outputTokens) }}</template>
        </el-table-column>
        <el-table-column label="费用">
          <template #default="{ row }">{{ money((row as api.AiDay).cost) }}</template>
        </el-table-column>
      </el-table>
      <div class="hint">
        同一道题只调用一次 DeepSeek，之后都用缓存。费用按「系统参数」里的单价估算（高峰时段原价、空闲时段半价，法定节假日按高峰算），实际以 DeepSeek 后台账单为准。
      </div>
    </div>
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
  display: flex;
  align-items: center;
  gap: 8px;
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
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.danger {
  color: var(--el-color-danger);
  font-size: 12px;
}
.hint {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
