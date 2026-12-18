<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/miniApp'
import { listModules } from '@/api/content'
import type { ExamModule } from '@/types/content'
import { THEME_PRESETS } from '@/utils/appTheme'
import brand from '@/brand.json'

const list = ref<api.MiniApp[]>([])
const modules = ref<ExamModule[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    ;[list.value, modules.value] = await Promise.all([api.listMiniApps(), listModules()])
  } finally {
    loading.value = false
  }
}
onMounted(load)

const moduleName = (id: number) => modules.value.find((m) => m.id === id)?.name ?? `#${id}`
function moduleText(row: api.MiniApp) {
  if (row.allModules) return '全部上架模块'
  return row.moduleIds.length ? row.moduleIds.map(moduleName).join('、') : '（一个都没勾）'
}
/** 小程序打开了哪些入口 */
function switchText(row: api.MiniApp) {
  const on = [row.mpPay && '购买', row.mpActivation && '激活码', row.mpRestore && '恢复错题', row.mpAi && 'AI 解析', row.mpRecite && '背诵'].filter(Boolean)
  return on.length ? on.join('、') : '都关闭'
}
const themeName = (t: string | null) => (t ? (THEME_PRESETS.find((p) => p.key === t)?.name ?? t) : '')
const payReady = (row: api.MiniApp) => !!row.xpayOfferId && !!(row.xpayEnv === 1 ? row.xpaySandboxAppKey : row.xpayAppKey)

const router = useRouter()
/** 添加 / 编辑都进单独的页面 */
const openEdit = (row?: api.MiniApp) => router.push({ name: 'miniAppEdit', params: { id: row ? row.id : 'new' } })

async function remove(row: api.MiniApp) {
  const extra = row.isDefault ? '它是默认小程序，删除后老的消息推送地址会改由下一个小程序处理。' : ''
  await ElMessageBox.confirm(`确定删除「${row.name}」吗？${extra}删除后这个小程序里不能微信登录；以后重新添加同一个 AppID，原来的微信绑定会恢复。`, '提示', {
    type: 'warning',
  })
  await api.deleteMiniApp(row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <span>一套后台可以接多个小程序：题库、账号、开通记录都共用，每个小程序单独配置微信登录、虚拟支付和消息推送，并可分别设置显示哪些模块。</span>
      <span class="spacer" />
      <el-button type="primary" icon="Plus" @click="openEdit()">添加小程序</el-button>
    </div>

    <el-table v-loading="loading" :data="list" border>
      <el-table-column label="名称" min-width="150">
        <template #default="{ row }">
          <el-link type="primary" underline="never" @click="openEdit(row as api.MiniApp)">{{ row.name }}</el-link>
          <el-tag v-if="row.type === 2" size="small" type="info">网页端</el-tag>
          <el-tag v-else-if="row.isDefault" size="small">默认</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="AppID" width="180">
        <template #default="{ row }"><span class="mono">{{ row.appid ?? '—' }}</span></template>
      </el-table-column>
      <el-table-column label="显示的模块" min-width="180">
        <template #default="{ row }">{{ moduleText(row as api.MiniApp) }}</template>
      </el-table-column>
      <el-table-column label="用户端名称 / 主题" min-width="150">
        <template #default="{ row }">
          {{ row.brandName || brand.name }}
          <span v-if="row.theme" class="sub">· {{ themeName(row.theme) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="打开的入口" width="150">
        <template #default="{ row }">
          <span v-if="row.type === 2" class="sub">—</span>
          <span v-else>{{ switchText(row as api.MiniApp) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="微信登录" width="100">
        <template #default="{ row }">
          <span v-if="row.type === 2" class="sub">—</span>
          <el-tag v-else :type="row.secret ? 'success' : 'info'">{{ row.secret ? '已配置' : '未配置' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="虚拟支付" width="120">
        <template #default="{ row }">
          <span v-if="row.type === 2" class="sub">—</span>
          <el-tag v-else-if="payReady(row as api.MiniApp)" :type="row.xpayEnv === 1 ? 'warning' : 'success'">
            {{ row.xpayEnv === 1 ? '沙箱' : '现网' }}
          </el-tag>
          <el-tag v-else type="info">未配置</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="绑定用户" width="100">
        <template #default="{ row }">{{ row.type === 2 ? '—' : row.bindCount }}</template>
      </el-table-column>
      <el-table-column label="操作" width="130">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row as api.MiniApp)">编辑</el-button>
          <el-button v-if="row.type !== 2" link type="danger" @click="remove(row as api.MiniApp)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

  </div>
</template>

<style scoped>
.sub {
  color: var(--el-text-color-secondary);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
</style>
