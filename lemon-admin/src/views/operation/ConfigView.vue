<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import AppThemeCard from './AppThemeCard.vue'
import DocumentCard from './DocumentCard.vue'

/** 主题配色有专门的选择卡片，不放在下面的通用表格里 */
const THEME_KEY = 'app.theme'

type Row = api.SysConfig & { draft: string }
const list = ref<Row[]>([])
const loading = ref(false)
/** 取值只有 1 / 0 的开关参数：显示成开关，切换即保存；值是开关两边的文字 */
const SWITCHES: Record<string, [string, string]> = {
  'notify.pay_order': ['推送', '不推送'],
}
const isSwitch = (key: string) => key in SWITCHES
/** 密钥参数：后端只返回后 4 位，输入框留空，填新值覆盖 */
const SECRET_KEYS: string[] = ['ai.deepseek_api_key']
/** 可以清空的密钥（清空 DeepSeek API Key = 关闭 AI 解析） */
const CLEARABLE: string[] = ['ai.deepseek_api_key']
const isSecret = (key: string) => SECRET_KEYS.includes(key)
const themeValue = computed(() => list.value.find((c) => c.configKey === THEME_KEY)?.configValue ?? 'paper')
const plainList = computed(() => list.value.filter((c) => c.configKey !== THEME_KEY))

async function load() {
  loading.value = true
  try {
    list.value = (await api.listConfigs()).map((c) => ({ ...c, draft: isSecret(c.configKey) ? '' : c.configValue }))
  } finally {
    loading.value = false
  }
}
onMounted(load)

const sending = ref('')
async function feishu(kind: 'test' | 'report') {
  sending.value = kind
  try {
    await (kind === 'test' ? api.sendFeishuTest() : api.sendDailyReport())
    ElMessage.success('已发送，请到飞书群查看')
  } finally {
    sending.value = ''
  }
}

async function toggle(row: Row, value: string) {
  try {
    await api.updateConfig(row.configKey, value)
    ElMessage.success(value === '1' ? '已开启' : '已关闭')
  } finally {
    load()
  }
}

const canSave = (row: Row) => (isSecret(row.configKey) ? row.draft.trim() !== '' : row.draft !== row.configValue)

async function save(row: Row) {
  await api.updateConfig(row.configKey, row.draft)
  ElMessage.success('已保存')
  load()
}

async function clearSecret(row: Row) {
  await ElMessageBox.confirm('清空后 AI 解析会对所有用户关闭（已生成的内容保留），确定吗？', '清空 API Key', { type: 'warning', confirmButtonText: '清空' })
  await api.updateConfig(row.configKey, '')
  ElMessage.success('已清空')
  load()
}

const aiTesting = ref(false)
async function testAi() {
  aiTesting.value = true
  try {
    ElMessage.success({ message: await api.testAi(), duration: 6000 })
  } finally {
    aiTesting.value = false
  }
}

const R = (r: unknown) => r as Row
</script>

<template>
  <div class="page-card">
    <AppThemeCard :value="themeValue" @saved="load" />
    <el-alert type="info" :closable="false" show-icon class="mini-tip" title="小程序的 AppID / AppSecret、虚拟支付、消息推送，以及购买、激活码、恢复错题入口开关已移到「系统 → 小程序管理」；首页标语、分享标题、主题、客服在那里也可以按小程序单独设置" />
    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="plainList" table-layout="auto" class="config-table">
      <el-table-column label="参数">
        <template #default="{ row: r }">
          <div class="param">
            <div class="remark clamp3" :title="R(r).remark ?? ''">{{ R(r).remark || '-' }}</div>
            <div class="sub mono nowrap">{{ R(r).configKey }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="值">
        <template #default="{ row }">
          <div class="value">
            <el-switch
              v-if="isSwitch(row.configKey)"
              :model-value="row.configValue === '1'"
              :active-text="SWITCHES[row.configKey][0]"
              :inactive-text="SWITCHES[row.configKey][1]"
              @change="(v: boolean | string | number) => toggle(row as Row, v ? '1' : '0')"
            />
            <el-input
              v-else-if="isSecret(row.configKey)"
              v-model="row.draft"
              type="password"
              show-password
              autocomplete="new-password"
              :placeholder="row.configValue ? `已设置（${row.configValue}），填新值覆盖` : '未设置'"
            />
            <el-input v-else v-model="row.draft" :title="row.draft" />
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="88" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button v-if="!isSwitch(R(r).configKey)" link type="primary" :disabled="!canSave(R(r))" @click="save(R(r))">保存</el-button>
            <el-button v-if="CLEARABLE.includes(R(r).configKey) && R(r).configValue" link class="muted-danger" @click="clearSecret(R(r))">清空</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>
    <div class="notify-card">
      <div>
        <div class="notify-title">飞书推送</div>
        <div class="notify-sub">重要告警（风险告警、系统异常、短信发送失败）即时推送，每天 9 点推送前一天的日报。先在上面填好 webhook 地址并保存。</div>
      </div>
      <div class="notify-btns">
        <el-button :loading="sending === 'test'" @click="feishu('test')">发送测试消息</el-button>
        <el-button :loading="sending === 'report'" @click="feishu('report')">推送昨天的日报</el-button>
      </div>
    </div>
    <div class="notify-card">
      <div>
        <div class="notify-title">AI 解析（DeepSeek）</div>
        <div class="notify-sub">在上面填好 DeepSeek API Key（ai.deepseek_api_key）并保存后，点这里用当前的 Key 和模型试一下；哪些题库显示「AI解析」在「题库管理」里开关。</div>
      </div>
      <div class="notify-btns">
        <el-button :loading="aiTesting" @click="testAi">测试 DeepSeek 连接</el-button>
      </div>
    </div>
    <DocumentCard />
  </div>
</template>

<style scoped>
.mini-tip {
  margin-bottom: 12px;
}
.notify-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px 20px;
  margin-top: 16px;
}
.notify-title {
  font-weight: 600;
}
.notify-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.notify-btns {
  flex-shrink: 0;
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.mono {
  font-family: ui-monospace, Menlo, monospace;
  font-size: 11px;
}
.param {
  min-width: 160px;
}
/* 说明最多三行，多余省略（悬停看全文）；允许换行计算，所以不会把列撑宽 */
.clamp3 {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.remark {
  color: var(--admin-ink);
  line-height: 1.5;
}
.value {
  min-width: 200px;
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
.config-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
