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
const themeName = (t: string | null) => (t ? (THEME_PRESETS.find((p) => p.key === t)?.name ?? t) : '默认配色')
/** 主题的主色：预设取浅色模式的主色，自定义的就是填的颜色；没单独设置时不显示色块 */
const themeColor = (t: string | null) => (t ? (THEME_PRESETS.find((p) => p.key === t)?.light.accent ?? t) : '')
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
      <span class="muted intro">一套后台可以接多个小程序：题库、账号、开通记录都共用，每个小程序单独配置微信登录、虚拟支付和消息推送，并可分别设置显示哪些模块。</span>
      <el-button type="primary" icon="Plus" @click="openEdit()">添加小程序</el-button>
    </div>

    <div v-loading="loading" class="apps">
      <div v-for="row in list" :key="row.id" class="app" @click="openEdit(row)">
        <div class="a-head">
          <span class="a-name">{{ row.name }}</span>
          <el-tag v-if="row.type === 2" size="small" type="info">网页端</el-tag>
          <el-tag v-else-if="row.isDefault" size="small">默认</el-tag>
        </div>
        <div class="a-appid mono">{{ row.appid ?? '浏览器打开，没有 AppID' }}</div>

        <dl class="a-fields">
          <dt>用户端</dt>
          <dd class="plain">
            <i v-if="themeColor(row.theme)" class="swatch" :style="{ background: themeColor(row.theme) }" />{{ row.brandName || brand.name
            }}<span class="sub"> · {{ themeName(row.theme) }}</span>
          </dd>
          <dt>显示模块</dt>
          <dd>{{ moduleText(row) }}</dd>
          <template v-if="row.type !== 2">
            <dt>打开入口</dt>
            <dd :class="{ sub: switchText(row) === '都关闭' }">{{ switchText(row) }}</dd>
            <dt>微信登录</dt>
            <dd>
              <el-tag size="small" :type="row.secret ? 'success' : 'info'">{{ row.secret ? '已配置' : '未配置' }}</el-tag>
              <span class="sub">绑定 {{ row.bindCount }} 人</span>
            </dd>
            <dt>虚拟支付</dt>
            <dd>
              <el-tag v-if="payReady(row)" size="small" :type="row.xpayEnv === 1 ? 'warning' : 'success'">
                {{ row.xpayEnv === 1 ? '沙箱' : '现网' }}
              </el-tag>
              <el-tag v-else size="small" type="info">未配置</el-tag>
            </dd>
          </template>
        </dl>

        <div class="a-foot">
          <el-button v-if="row.type !== 2" link type="danger" @click.stop="remove(row)">删除</el-button>
          <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
        </div>
      </div>
      <el-empty v-if="!loading && !list.length" description="还没有小程序" />
    </div>
  </div>
</template>

<style scoped>
.muted {
  color: var(--admin-secondary);
  font-size: 13px;
}
.intro {
  flex: 1 1 320px;
  min-width: 0;
}
.sub {
  color: var(--el-text-color-secondary);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.apps {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
  min-height: 120px;
}
.app {
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 12px 16px 14px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.app:hover {
  background: var(--admin-hover);
  border-color: var(--admin-border-strong);
}
.a-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 28px;
}
.a-name {
  font-weight: 600;
  font-size: 15px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.a-appid {
  margin-top: 2px;
  font-size: 12px;
  color: var(--admin-muted);
}
.a-fields {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 8px 12px;
  margin: 14px 0 12px;
  font-size: 13px;
  line-height: 22px;
}
.a-fields dt {
  color: var(--admin-muted);
  white-space: nowrap;
}
.a-fields dd {
  margin: 0;
  min-width: 0;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  word-break: break-all;
}
.a-foot {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--admin-border);
  display: flex;
  justify-content: flex-end;
}
.a-fields dd.plain {
  display: block;
}
.swatch {
  display: inline-block;
  vertical-align: -1px;
  margin-right: 6px;
  width: 12px;
  height: 12px;
  border-radius: 3px;
  box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.08);
}
</style>
