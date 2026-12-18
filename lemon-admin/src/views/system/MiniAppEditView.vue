<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import * as api from '@/api/miniApp'
import { listModules } from '@/api/content'
import { listConfigs } from '@/api/operation'
import type { ExamModule } from '@/types/content'
import { THEME_PRESETS, isCustomColor } from '@/utils/appTheme'
import brand from '@/brand.json'

/** 小程序（网页端）的编辑页：/system/mini-apps/new 添加，/system/mini-apps/:id 编辑 */
const route = useRoute()
const router = useRouter()
const isNew = route.params.id === 'new'
const appId = isNew ? 0 : Number(route.params.id)

const app = ref<api.MiniApp | null>(null)
const modules = ref<ExamModule[]>([])
/** 系统参数里的默认值，用作「留空用系统参数」的提示 */
const sysConfig = ref<Record<string, string>>({})
const loading = ref(true)
const notFound = ref(false)

const emptyForm = (): Required<api.MiniAppSave> => ({
  name: '',
  appid: '',
  secret: '',
  xpayOfferId: '',
  xpayAppKey: '',
  xpaySandboxAppKey: '',
  xpayEnv: 0,
  msgToken: '',
  msgAesKey: '',
  allModules: true,
  moduleIds: [],
  sort: 0,
  brandName: '',
  slogan: '',
  shareTitle: '',
  theme: '',
  serviceWechat: '',
  serviceNote: '',
  mpPay: false,
  mpActivation: false,
  mpRestore: false,
  mpAi: false,
  mpRecite: true,
})
const form = reactive(emptyForm())
const formRef = ref<FormInstance>()
const isWeb = computed(() => app.value?.type === 2)

/** 打开页面时的表单内容，用来判断有没有没保存的修改 */
const snapshot = ref('')
const dirty = computed(() => !loading.value && JSON.stringify(form) !== snapshot.value)

function fill(row: api.MiniApp | null) {
  Object.assign(
    form,
    emptyForm(),
    row
      ? {
          name: row.name,
          appid: row.appid ?? '',
          xpayOfferId: row.xpayOfferId ?? '',
          xpayEnv: row.xpayEnv,
          msgToken: row.msgToken ?? '',
          allModules: row.allModules,
          moduleIds: [...row.moduleIds],
          sort: row.sort,
          brandName: row.brandName ?? '',
          slogan: row.slogan ?? '',
          shareTitle: row.shareTitle ?? '',
          theme: row.theme ?? '',
          serviceWechat: row.serviceWechat ?? '',
          serviceNote: row.serviceNote ?? '',
          mpPay: row.mpPay,
          mpActivation: row.mpActivation,
          mpRestore: row.mpRestore,
          mpAi: row.mpAi,
          mpRecite: row.mpRecite,
        }
      : {},
  )
  snapshot.value = JSON.stringify(form)
}

async function load() {
  loading.value = true
  try {
    const [apps, mods, configs] = await Promise.all([api.listMiniApps(), listModules(), listConfigs().catch(() => [])])
    modules.value = mods
    sysConfig.value = Object.fromEntries(configs.map((c) => [c.configKey, c.configValue ?? '']))
    if (!isNew) {
      app.value = apps.find((a) => a.id === appId) ?? null
      notFound.value = !app.value
    }
    fill(app.value)
  } finally {
    loading.value = false
  }
}
onMounted(load)

// ---- 分区导航 ----
const sections = computed(() =>
  [
    { id: 'sec-basic', title: '基本信息' },
    { id: 'sec-modules', title: '显示的模块' },
    { id: 'sec-display', title: '用户端显示' },
    { id: 'sec-switches', title: '入口开关', mini: true },
    { id: 'sec-login', title: '微信登录', mini: true },
    { id: 'sec-pay', title: '虚拟支付', mini: true },
    { id: 'sec-msg', title: '消息推送', mini: true },
  ].filter((s) => !s.mini || !isWeb.value),
)
/** 锚点链接不改地址栏，只滚动 */
const preventJump = (e: MouseEvent) => e.preventDefault()

// ---- 各分区的状态 ----
const moduleName = (id: number) => modules.value.find((m) => m.id === id)?.name ?? `#${id}`
const loginReady = computed(() => !!app.value?.secret)
const payReady = computed(() => {
  const a = app.value
  return !!a && !!a.xpayOfferId && !!(a.xpayEnv === 1 ? a.xpaySandboxAppKey : a.xpayAppKey)
})
const msgReady = computed(() => !!app.value?.msgToken && !!app.value?.msgAesKey)

/** 「留空用系统参数」提示里带上现在的默认值 */
function fallback(key: string, def = '') {
  const v = sysConfig.value[key] || def
  return v ? `留空用系统参数「${v}」` : '留空用系统参数（未设置）'
}
const sysThemeName = computed(() => {
  const t = sysConfig.value['app.theme'] || 'paper'
  return THEME_PRESETS.find((p) => p.key === t)?.name ?? t
})

// ---- 主题：预设色块 + 自定义颜色 ----
const customColor = computed<string | null>({
  get: () => (isCustomColor(form.theme) ? form.theme : null),
  set: (v) => (form.theme = v ? v.toLowerCase() : ''),
})

/** 密钥输入框的占位：已设置的显示后 4 位，留空不改 */
const keyHolder = (masked: string | null | undefined) => (masked ? `已设置（${masked}），留空不改` : '未设置')

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

// ---- 保存 ----
const saving = ref(false)
async function save() {
  if (saving.value || loading.value || notFound.value) return
  try {
    await formRef.value?.validate()
  } catch {
    ElMessage.warning('有内容没填对，已定位到出错的地方')
    return
  }
  if (!form.allModules && form.moduleIds.length === 0) {
    ElMessage.warning('请至少勾选一个模块')
    document.getElementById('sec-modules')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    return
  }
  saving.value = true
  try {
    if (isNew) {
      const id = await api.createMiniApp(form)
      snapshot.value = JSON.stringify(form)
      ElMessage.success('已添加')
      router.replace({ name: 'miniAppEdit', params: { id } })
    } else {
      await api.updateMiniApp(appId, form)
      ElMessage.success('已保存')
      await load()
    }
  } finally {
    saving.value = false
  }
}

function back() {
  router.push({ name: 'miniApps' })
}

async function remove() {
  const a = app.value
  if (!a) return
  const extra = a.isDefault ? '它是默认小程序，删除后老的消息推送地址会改由下一个小程序处理。' : ''
  await ElMessageBox.confirm(
    `确定删除「${a.name}」吗？${extra}删除后这个小程序里不能微信登录；以后重新添加同一个 AppID，原来的微信绑定会恢复。`,
    '提示',
    { type: 'warning' },
  )
  await api.deleteMiniApp(a.id)
  snapshot.value = JSON.stringify(form)
  ElMessage.success('已删除')
  back()
}

// ---- 没保存就离开时提醒；Ctrl / ⌘ + S 保存 ----
onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('有修改还没保存，确定离开吗？', '提示', {
      type: 'warning',
      confirmButtonText: '不保存，离开',
      cancelButtonText: '留在这里',
    })
    return true
  } catch {
    return false
  }
})
function onBeforeUnload(e: BeforeUnloadEvent) {
  if (dirty.value) e.preventDefault()
}
function onKeydown(e: KeyboardEvent) {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 's') {
    e.preventDefault()
    save()
  }
}
onMounted(() => {
  window.addEventListener('beforeunload', onBeforeUnload)
  window.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', onBeforeUnload)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div class="edit-page">
    <!-- 顶栏：随页面滚动固定在上方 -->
    <div class="head">
      <el-button icon="ArrowLeft" @click="back">返回列表</el-button>
      <span class="title">{{ isNew ? '添加小程序' : app ? `编辑「${app.name}」` : '编辑' }}</span>
      <el-tag v-if="isWeb" size="small" type="info">网页端</el-tag>
      <el-tag v-else-if="app?.isDefault" size="small">默认</el-tag>
      <span v-if="dirty" class="dirty">有修改未保存</span>
      <span class="spacer" />
      <el-button v-if="app && !isWeb" type="danger" plain @click="remove">删除</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading || notFound" @click="save">保存</el-button>
    </div>

    <el-empty v-if="notFound" description="没有找到这个小程序，可能已被删除">
      <el-button type="primary" @click="back">返回列表</el-button>
    </el-empty>

    <div v-else v-loading="loading" class="body">
      <aside class="nav">
        <el-anchor container=".main" :offset="80" :bound="20" @click="preventJump">
          <el-anchor-link v-for="s in sections" :key="s.id" :href="`#${s.id}`" :title="s.title" />
        </el-anchor>
        <div class="nav-tip">Ctrl / ⌘ + S 保存</div>
      </aside>

      <el-form ref="formRef" class="sections" :model="form" label-width="130px" scroll-to-error :scroll-into-view-options="{ block: 'center' }">
        <!-- 基本信息 -->
        <section id="sec-basic" class="sec">
          <div class="sec-head">
            <h3>基本信息</h3>
            <span class="sec-desc">后台里用来区分各端，用户看不到</span>
          </div>
          <el-form-item label="后台名称" prop="name" :rules="{ required: true, message: '请输入名称' }">
            <el-input v-model="form.name" maxlength="32" placeholder="后台里区分用，如「柠檬题海」「教招刷题」" class="w-md" />
          </el-form-item>
          <el-form-item label="排序">
            <el-input-number v-model="form.sort" :min="0" />
            <div class="form-hint">越小越靠前；排在最前面的小程序是「默认小程序」（老订单、老的消息推送地址都由它处理）</div>
          </el-form-item>
          <el-form-item v-if="app && !isWeb" label="绑定用户">
            {{ app.bindCount }} 人
          </el-form-item>
        </section>

        <!-- 显示的模块 -->
        <section id="sec-modules" class="sec">
          <div class="sec-head">
            <h3>显示的模块</h3>
            <span class="sec-desc">
              {{ form.allModules ? '全部上架模块' : form.moduleIds.length ? form.moduleIds.map(moduleName).join('、') : '一个都没勾' }}
            </span>
          </div>
          <el-form-item label="显示">
            <el-radio-group v-model="form.allModules">
              <el-radio :value="true">全部上架模块</el-radio>
              <el-radio :value="false">只显示勾选的</el-radio>
            </el-radio-group>
            <div class="form-hint">
              「全部」时以后新建的模块会自动显示。没显示的模块：首页、错题本、收藏、笔记、打卡、背诵、购买里都看不到，题库也打不开；
              用户的开通记录不受影响，换到显示它的小程序里照常能用。
            </div>
          </el-form-item>
          <el-form-item v-if="!form.allModules" label="模块">
            <el-checkbox-group v-model="form.moduleIds">
              <el-checkbox v-for="m in modules" :key="m.id" :value="m.id" border>
                {{ m.name }}<span v-if="m.status !== 1" class="sub">（已下架）</span>
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>
        </section>

        <!-- 用户端显示 -->
        <section id="sec-display" class="sec">
          <div class="sec-head">
            <h3>用户端显示</h3>
            <span class="sec-desc">留空的用「系统 → 系统参数」里的设置</span>
          </div>
          <el-form-item label="显示名称">
            <el-input v-model.trim="form.brandName" maxlength="32" :placeholder="`留空用「${brand.name}」`" class="w-md" />
            <div class="form-hint">
              首页标题、分销海报、购买页提示里显示的名称。协议文档里写 <code v-text="'{{名称}}'" /> 的地方也会换成它。
            </div>
          </el-form-item>
          <el-form-item label="首页标语">
            <el-input v-model.trim="form.slogan" maxlength="20" show-word-limit :placeholder="fallback('app.home_slogan', brand.slogan)" class="w-md" />
          </el-form-item>
          <el-form-item v-if="!isWeb" label="分享标题">
            <el-input v-model.trim="form.shareTitle" maxlength="30" show-word-limit :placeholder="fallback('app.share_title', brand.shareTitle)" class="w-md" />
          </el-form-item>
          <el-form-item label="主题配色">
            <div class="themes">
              <button type="button" class="theme-chip" :class="{ on: !form.theme }" @click="form.theme = ''">
                跟随系统参数<span class="sub">（{{ sysThemeName }}）</span>
              </button>
              <button
                v-for="p in THEME_PRESETS"
                :key="p.key"
                type="button"
                class="theme-chip"
                :class="{ on: form.theme === p.key }"
                @click="form.theme = p.key"
              >
                <span class="swatch" :style="{ background: p.light.accent }" />{{ p.name }}
              </button>
              <span class="theme-chip" :class="{ on: !!customColor }">
                <el-color-picker v-model="customColor" size="small" />自定义
              </span>
            </div>
          </el-form-item>
          <el-form-item label="客服微信号">
            <el-input v-model.trim="form.serviceWechat" maxlength="40" :placeholder="fallback('app.service_wechat')" class="w-md" />
          </el-form-item>
          <el-form-item label="客服说明">
            <el-input v-model.trim="form.serviceNote" maxlength="100" show-word-limit :placeholder="fallback('app.service_note')" class="w-lg" />
          </el-form-item>
        </section>

        <template v-if="!isWeb">
          <!-- 入口开关 -->
          <section id="sec-switches" class="sec">
            <div class="sec-head">
              <h3>入口开关</h3>
              <span class="sec-desc">只影响这个小程序；网页端不用设</span>
            </div>
            <el-form-item label="购买入口">
              <el-switch v-model="form.mpPay" active-text="显示" inactive-text="隐藏" />
              <div class="form-hint">这个小程序还没开通虚拟支付、没配好道具时要关掉，否则用户下单会失败</div>
            </el-form-item>
            <el-form-item label="激活码入口">
              <el-switch v-model="form.mpActivation" active-text="显示" inactive-text="隐藏" />
              <div class="form-hint">提交审核期间建议关闭</div>
            </el-form-item>
            <el-form-item label="恢复错题入口">
              <el-switch v-model="form.mpRestore" active-text="显示" inactive-text="隐藏" />
              <div class="form-hint">「恢复老系统错题」，只有导入过老系统数据才有用</div>
            </el-form-item>
            <el-form-item label="AI 解析">
              <el-switch v-model="form.mpAi" active-text="显示" inactive-text="隐藏" />
              <div class="form-hint">带 AI 生成内容的版本提审可能要「深度合成」类目资质，没办下来前建议关闭；打开后还要填了 DeepSeek Key、题库开了 AI 解析才显示</div>
            </el-form-item>
            <el-form-item label="背诵标签页">
              <el-switch v-model="form.mpRecite" active-text="显示" inactive-text="隐藏" />
              <div class="form-hint">底部的「背诵」标签页。这个小程序显示的模块没有背诵资料时关掉，免得审核时点进去是空的；打开后还要这个小程序能看到背诵资料才显示（「内容 → 背诵资料」的所属模块）</div>
            </el-form-item>
          </section>

          <!-- 微信登录 -->
          <section id="sec-login" class="sec">
            <div class="sec-head">
              <h3>微信登录</h3>
              <el-tag v-if="!isNew" size="small" :type="loginReady ? 'success' : 'info'">{{ loginReady ? '已配置' : '未配置' }}</el-tag>
              <span class="sec-desc">小程序后台 → 开发管理 → 开发设置</span>
            </div>
            <el-form-item label="AppID" prop="appid" :rules="{ required: true, pattern: /^wx[0-9a-z]{16}$/, message: 'AppID 是 wx 开头的 18 位字符' }">
              <el-input v-model.trim="form.appid" :disabled="!!app && app.bindCount > 0" placeholder="wx 开头的 18 位字符" class="w-md mono" />
              <div v-if="app && app.bindCount > 0" class="form-hint">已有用户绑定，AppID 不能再改</div>
            </el-form-item>
            <el-form-item label="AppSecret">
              <el-input v-model.trim="form.secret" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(app?.secret)" class="w-md" />
              <div class="form-hint">保存时会先向微信校验，填错了不会保存</div>
            </el-form-item>
          </section>

          <!-- 虚拟支付 -->
          <section id="sec-pay" class="sec">
            <div class="sec-head">
              <h3>虚拟支付</h3>
              <el-tag v-if="!isNew" size="small" :type="payReady ? (app?.xpayEnv === 1 ? 'warning' : 'success') : 'info'">
                {{ payReady ? (app?.xpayEnv === 1 ? '沙箱' : '现网') : '未配置' }}
              </el-tag>
              <span class="sec-desc">小程序后台 → 虚拟支付 → 基本配置</span>
            </div>
            <el-form-item label="OfferID">
              <el-input v-model.trim="form.xpayOfferId" placeholder="虚拟支付 → 基本配置" class="w-md mono" />
            </el-form-item>
            <el-form-item label="现网 AppKey">
              <el-input v-model.trim="form.xpayAppKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(app?.xpayAppKey)" class="w-md" />
            </el-form-item>
            <el-form-item label="沙箱 AppKey">
              <el-input v-model.trim="form.xpaySandboxAppKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(app?.xpaySandboxAppKey)" class="w-md" />
            </el-form-item>
            <el-form-item label="环境">
              <el-radio-group v-model="form.xpayEnv">
                <el-radio :value="0">现网</el-radio>
                <el-radio :value="1">沙箱（测试用）</el-radio>
              </el-radio-group>
              <div class="form-hint">
                这个小程序的虚拟支付后台要建好和「购买设置」里一样的道具（道具 ID、价格都一致），否则用户下单会失败。沙箱测完一定改回现网。
              </div>
            </el-form-item>
          </section>

          <!-- 消息推送 -->
          <section id="sec-msg" class="sec">
            <div class="sec-head">
              <h3>消息推送</h3>
              <el-tag v-if="!isNew" size="small" :type="msgReady ? 'success' : 'info'">{{ msgReady ? '已配置' : '未配置' }}</el-tag>
              <span class="sec-desc">虚拟支付的发货、退款通知都靠它</span>
            </div>
            <el-form-item label="URL">
              <template v-if="form.appid">
                <span class="mono">https://接口域名/api/wx/message/{{ form.appid }}</span>
                <el-button link type="primary" @click="copy(`/api/wx/message/${form.appid}`)">复制路径</el-button>
              </template>
              <span v-else class="sub">填好 AppID 后显示</span>
              <div class="form-hint">
                小程序后台 → 开发管理 → 消息推送，URL 填这个地址（接口域名和 request 合法域名一样），数据格式选 JSON。
                Token 和 EncodingAESKey 先在这里保存，再到微信后台点提交。
              </div>
            </el-form-item>
            <el-form-item label="Token">
              <el-input v-model.trim="form.msgToken" placeholder="和小程序后台填的一致" class="w-md mono" />
            </el-form-item>
            <el-form-item label="EncodingAESKey">
              <el-input v-model.trim="form.msgAesKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(app?.msgAesKey)" class="w-md" />
            </el-form-item>
          </section>
        </template>
      </el-form>
    </div>
  </div>
</template>

<style scoped>
.head {
  position: sticky;
  /* 主区域上下有 20px 内边距，贴着可视区顶部 */
  top: -20px;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 10px;
  margin: -20px -20px 16px;
  padding: 12px 20px;
  background: var(--el-bg-color);
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.dirty {
  font-size: 12px;
  color: var(--el-color-warning);
}
.spacer {
  flex: 1;
}
.body {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  min-height: 300px;
}
.nav {
  position: sticky;
  top: 60px;
  flex: none;
  width: 150px;
  padding: 12px 8px;
  background: var(--el-bg-color);
  border-radius: 8px;
}
.nav-tip {
  margin-top: 12px;
  padding-left: 12px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}
.sections {
  flex: 1;
  min-width: 0;
  max-width: 920px;
}
/* 底部留白：让最后几个分区也能滚到顶部，左边导航点得到位 */
.sections::after {
  content: '';
  display: block;
  height: calc(100vh - 360px);
}
.sec {
  margin-bottom: 16px;
  padding: 18px 24px 6px;
  background: var(--el-bg-color);
  border-radius: 8px;
}
.sec-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.sec-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}
.sec-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.w-md {
  width: 420px;
  max-width: 100%;
}
.w-lg {
  width: 620px;
  max-width: 100%;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.sub {
  color: var(--el-text-color-secondary);
}
.mono,
.mono :deep(input) {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.themes {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.theme-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  font-size: 13px;
  color: var(--el-text-color-regular);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 16px;
  cursor: pointer;
}
.theme-chip:hover {
  border-color: var(--el-color-primary-light-5);
}
.theme-chip.on {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.theme-chip :deep(.el-color-picker__trigger) {
  width: 20px;
  height: 20px;
  padding: 0;
  border: none;
}
.swatch {
  display: inline-block;
  width: 12px;
  height: 12px;
  border-radius: 50%;
}
</style>
