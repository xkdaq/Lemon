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
</script>

<template>
  <div class="page-card">
    <AppThemeCard :value="themeValue" @saved="load" />
    <el-alert type="info" :closable="false" show-icon class="mini-tip" title="小程序的 AppID / AppSecret、虚拟支付、消息推送，以及购买、激活码、恢复错题入口开关已移到「系统 → 小程序管理」；首页标语、分享标题、主题、客服在那里也可以按小程序单独设置" />
    <el-table v-loading="loading" :data="plainList" border>
      <el-table-column prop="remark" label="说明" min-width="260" />
      <el-table-column prop="configKey" label="参数键" width="220" />
      <el-table-column label="值" width="220">
        <template #default="{ row }">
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
          <el-input v-else v-model="row.draft" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button v-if="!isSwitch(row.configKey)" link type="primary" :disabled="!canSave(row as Row)" @click="save(row as Row)">保存</el-button>
          <el-button v-if="CLEARABLE.includes(row.configKey) && row.configValue" link type="danger" @click="clearSecret(row as Row)">清空</el-button>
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
</style>
