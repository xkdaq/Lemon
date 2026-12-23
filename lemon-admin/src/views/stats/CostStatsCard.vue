<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as api from '@/api/stats'
import LineChart from '@/components/LineChart.vue'
import { money } from '@/utils/money'

/**
 * 数据统计 · 成本：AI 解析（DeepSeek）和短信。
 * AI 费用是每次调用时按单价估算记下的；短信费用 = 已提交条数 × 系统参数「短信单价」，没填单价只显示条数。
 */
const router = useRouter()
const days = ref(30)
const stats = ref<api.CostStats>()
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    stats.value = await api.getCost(days.value)
  } finally {
    loading.value = false
  }
}
onMounted(load)

const price = computed(() => (stats.value?.smsPrice == null ? null : Number(stats.value.smsPrice)))
const smsCost = (count: number) => (price.value == null ? 0 : count * price.value)

const tiles = computed(() => {
  const s = stats.value
  if (!s) return []
  return [
    { label: '今日', sum: s.today },
    { label: '本月', sum: s.month },
    { label: `近 ${days.value} 天`, sum: s.period },
    { label: '累计', sum: s.total },
  ].map(({ label, sum }) => {
    const ai = Number(sum.aiCost)
    const sms = smsCost(sum.sms)
    return { label, total: money(ai + sms), ai: money(ai), sms: price.value == null ? null : money(sms), smsCount: sum.sms }
  })
})

/** 短信剩余：按所选区间的日均条数估算还能用几天 */
const remaining = computed(() => {
  const s = stats.value
  if (!s || s.smsRemaining == null) return null
  const perDay = s.period.sms / days.value
  return {
    count: s.smsRemaining,
    low: s.smsRemaining <= s.smsAlertThreshold,
    daysLeft: perDay > 0 ? Math.floor(s.smsRemaining / perDay) : null,
  }
})

const list = computed(() => stats.value?.days ?? [])
const labels = computed(() => list.value.map((d) => d.date))
/** 折线图刻度是整数：每天合计都不到 5 元时按「分」画，免得贴着 0 */
const chart = computed(() => {
  const rows = list.value.map((d) => ({ ai: Number(d.aiCost), sms: smsCost(d.sms) }))
  const inFen = Math.max(0, ...rows.map((r) => r.ai + r.sms)) < 5
  const round = (v: number) => Math.round(v * (inFen ? 10000 : 100)) / 100
  const series = [{ name: 'AI 解析', color: '#c5523b', data: rows.map((r) => round(r.ai)) }]
  if (price.value != null) {
    series.unshift({ name: '合计', color: '#181a18', data: rows.map((r) => round(r.ai + r.sms)) })
    series.push({ name: '短信', color: '#6f8c1d', data: rows.map((r) => round(r.sms)) })
  }
  return { unit: inFen ? '分' : '元', series }
})
const rows = computed(() => [...list.value].reverse())
</script>

<template>
  <div class="page-card">
    <div class="head">
      <h4 class="section-title">成本</h4>
      <el-radio-group v-model="days" size="small" @change="load">
        <el-radio-button :value="7">近 7 天</el-radio-button>
        <el-radio-button :value="30">近 30 天</el-radio-button>
        <el-radio-button :value="90">近 90 天</el-radio-button>
      </el-radio-group>
    </div>
    <div v-loading="loading">
      <el-alert v-if="stats && price == null" type="warning" :closable="false" show-icon class="notice">
        还没填短信单价，下面只算了 AI 的费用。到「系统参数」里填 sms.price（元 / 条）后就会算上短信。
        <el-button link type="primary" @click="router.push({ name: 'configs' })">去填写</el-button>
      </el-alert>
      <div class="tiles">
        <div v-for="t in tiles" :key="t.label" class="tile">
          <div class="tile-label">{{ t.label }}</div>
          <div class="tile-value">{{ t.total }}</div>
          <div class="tile-sub">
            <span>AI 解析 {{ t.ai }}</span>
            <span>短信 <template v-if="t.sms">{{ t.sms }} · </template>{{ t.smsCount.toLocaleString() }} 条</span>
          </div>
        </div>
        <div v-if="stats" class="tile" :class="{ low: remaining?.low }">
          <div class="tile-label">短信剩余</div>
          <template v-if="remaining">
            <div class="tile-value">{{ remaining.count.toLocaleString() }} 条</div>
            <div class="tile-sub">
              <span v-if="remaining.daysLeft != null">按近 {{ days }} 天用量约够 {{ remaining.daysLeft }} 天</span>
              <span>降到 {{ stats.smsAlertThreshold }} 条时飞书告警</span>
            </div>
          </template>
          <template v-else>
            <div class="tile-value muted-value">没填</div>
            <div class="tile-sub">
              <span>在「系统参数」填 sms.remaining 后，每发一条自动减 1
                <el-button link type="primary" size="small" @click="router.push({ name: 'configs' })">去填写</el-button>
              </span>
            </div>
          </template>
        </div>
      </div>
      <div class="chart-box">
        <div class="chart-title">每天费用（{{ chart.unit }}）</div>
        <LineChart :labels="labels" :series="chart.series" :unit="chart.unit" :height="200" />
      </div>
      <el-table :data="rows" border size="small" max-height="300" style="margin-top: 12px">
        <el-table-column prop="date" label="日期" width="110" />
        <el-table-column label="合计">
          <template #default="{ row }">
            <b>{{ money(Number((row as api.CostDay).aiCost) + smsCost((row as api.CostDay).sms)) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="AI 解析">
          <template #default="{ row }">
            {{ money((row as api.CostDay).aiCost) }}
            <span v-if="(row as api.CostDay).aiCalls" class="muted">（调用 {{ (row as api.CostDay).aiCalls }} 次）</span>
          </template>
        </el-table-column>
        <el-table-column label="短信">
          <template #default="{ row }">
            <template v-if="price != null">{{ money(smsCost((row as api.CostDay).sms)) }}</template>
            <span :class="{ muted: price != null }">{{ price != null ? '（' : '' }}{{ (row as api.CostDay).sms }} 条{{ price != null ? '）' : '' }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="hint">
        AI 费用按 DeepSeek 调用记录估算（「系统参数」里的单价，空闲时段半价）；短信费用 = 已提交条数 ×
        短信单价{{ price != null ? `（现在 ${money(price)} / 条）` : '' }}，提交失败和开发环境没实际发的不算。实际以各平台账单为准。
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
}
.notice {
  margin-bottom: 12px;
}
.tiles {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.tile {
  background: var(--admin-hover);
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 12px 16px;
}
.tile.low {
  background: var(--el-color-danger-light-9);
  border-color: var(--el-color-danger-light-7);
}
.tile.low .tile-value {
  color: var(--el-color-danger);
}
.muted-value {
  color: var(--admin-secondary) !important;
}
.tile-label {
  color: var(--admin-secondary);
  font-size: 12px;
}
.tile-value {
  margin-top: 2px;
  font-size: 24px;
  font-weight: 650;
  color: var(--admin-ink);
  font-variant-numeric: tabular-nums;
}
.tile-sub {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: 6px;
  color: var(--admin-secondary);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.chart-box {
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 14px 16px;
  background: var(--admin-surface);
}
.chart-title {
  font-size: 12px;
  color: var(--admin-secondary);
  margin-bottom: 4px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.hint {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
