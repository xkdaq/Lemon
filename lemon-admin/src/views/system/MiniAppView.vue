<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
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
  const on = [row.mpPay && '购买', row.mpActivation && '激活码', row.mpRestore && '恢复错题'].filter(Boolean)
  return on.length ? on.join('、') : '都关闭'
}
const themeName = (t: string | null) => (t ? (THEME_PRESETS.find((p) => p.key === t)?.name ?? t) : '')
const payReady = (row: api.MiniApp) => !!row.xpayOfferId && !!(row.xpayEnv === 1 ? row.xpaySandboxAppKey : row.xpayAppKey)

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

// ---- 编辑弹窗 ----
const dialogVisible = ref(false)
const editing = ref<api.MiniApp | null>(null)
const formRef = ref<FormInstance>()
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
})
const form = reactive(emptyForm())
const isWeb = computed(() => editing.value?.type === 2)
const saving = ref(false)

function openDialog(row?: api.MiniApp) {
  editing.value = row ?? null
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
        }
      : {},
  )
  dialogVisible.value = true
}

/** 密钥输入框的占位：已设置的显示后 4 位，留空不改 */
const keyHolder = (masked: string | undefined) => (masked ? `已设置（${masked}），留空不改` : '未设置')

async function save() {
  await formRef.value?.validate()
  if (!form.allModules && form.moduleIds.length === 0) {
    ElMessage.warning('请至少勾选一个模块')
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await api.updateMiniApp(editing.value.id, form)
    } else {
      await api.createMiniApp(form)
    }
    ElMessage.success('保存成功')
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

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
      <el-button type="primary" icon="Plus" @click="openDialog()">添加小程序</el-button>
    </div>

    <el-table v-loading="loading" :data="list" border>
      <el-table-column label="名称" min-width="150">
        <template #default="{ row }">
          {{ row.name }}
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
          <el-button link type="primary" @click="openDialog(row as api.MiniApp)">编辑</el-button>
          <el-button v-if="row.type !== 2" link type="danger" @click="remove(row as api.MiniApp)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? `编辑「${editing.name}」` : '添加小程序'" width="640px">
      <el-form ref="formRef" :model="form" label-width="130px">
        <el-form-item label="后台名称" prop="name" :rules="{ required: true, message: '请输入名称' }">
          <el-input v-model="form.name" maxlength="32" placeholder="后台里区分用，如「柠檬题海」「教招刷题」" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>

        <el-divider content-position="left">显示的模块</el-divider>
        <el-form-item label="显示">
          <el-radio-group v-model="form.allModules">
            <el-radio :value="true">全部上架模块</el-radio>
            <el-radio :value="false">只显示勾选的</el-radio>
          </el-radio-group>
          <div class="form-hint">
            「全部」时以后新建的模块会自动显示。没显示的模块：首页、错题本、收藏、笔记、打卡、购买里都看不到，题库也打不开；
            用户的开通记录不受影响，换到显示它的小程序里照常能用。
          </div>
        </el-form-item>
        <el-form-item v-if="!form.allModules" label="模块">
          <el-checkbox-group v-model="form.moduleIds">
            <el-checkbox v-for="m in modules" :key="m.id" :value="m.id">
              {{ m.name }}<span v-if="m.status !== 1" class="sub">（已下架）</span>
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>

        <el-divider content-position="left">用户端显示</el-divider>
        <el-form-item label="显示名称">
          <el-input v-model.trim="form.brandName" maxlength="32" :placeholder="`留空用「${brand.name}」`" />
          <div class="form-hint">
            首页标题、分销海报、购买页提示里显示的名称。协议文档里写 <code v-text="'{{名称}}'" /> 的地方也会换成它。
          </div>
        </el-form-item>
        <el-form-item label="首页标语">
          <el-input v-model.trim="form.slogan" maxlength="20" show-word-limit placeholder="留空用系统参数" />
        </el-form-item>
        <el-form-item v-if="!isWeb" label="分享标题">
          <el-input v-model.trim="form.shareTitle" maxlength="30" show-word-limit placeholder="留空用系统参数" />
        </el-form-item>
        <el-form-item label="主题配色">
          <el-select v-model="form.theme" filterable allow-create default-first-option placeholder="跟随系统参数" clearable style="width: 240px">
            <el-option label="跟随系统参数" value="" />
            <el-option v-for="p in THEME_PRESETS" :key="p.key" :label="p.name" :value="p.key">
              <span class="swatch" :style="{ background: p.light.accent }" />{{ p.name }}
            </el-option>
          </el-select>
          <div class="form-hint">也可以直接输入 #RRGGBB 格式的主色</div>
        </el-form-item>
        <el-form-item label="客服微信号">
          <el-input v-model.trim="form.serviceWechat" maxlength="40" placeholder="留空用系统参数" />
        </el-form-item>
        <el-form-item label="客服说明">
          <el-input v-model.trim="form.serviceNote" maxlength="100" placeholder="留空用系统参数，如服务时间" />
        </el-form-item>

        <template v-if="!isWeb">
          <el-divider content-position="left">入口开关</el-divider>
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

          <el-divider content-position="left">微信登录</el-divider>
          <el-form-item label="AppID" prop="appid" :rules="{ required: true, pattern: /^wx[0-9a-z]{16}$/, message: 'AppID 是 wx 开头的 18 位字符' }">
            <el-input v-model.trim="form.appid" :disabled="!!editing && editing.bindCount > 0" placeholder="小程序后台 → 开发管理 → 开发设置" />
            <div v-if="editing && editing.bindCount > 0" class="form-hint">已有用户绑定，AppID 不能再改</div>
          </el-form-item>
          <el-form-item label="AppSecret">
            <el-input v-model.trim="form.secret" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(editing?.secret)" />
            <div class="form-hint">保存时会先向微信校验，填错了不会保存</div>
          </el-form-item>

          <el-divider content-position="left">虚拟支付</el-divider>
          <el-form-item label="OfferID">
            <el-input v-model.trim="form.xpayOfferId" placeholder="虚拟支付 → 基本配置" />
          </el-form-item>
          <el-form-item label="现网 AppKey">
            <el-input v-model.trim="form.xpayAppKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(editing?.xpayAppKey)" />
          </el-form-item>
          <el-form-item label="沙箱 AppKey">
            <el-input v-model.trim="form.xpaySandboxAppKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(editing?.xpaySandboxAppKey)" />
          </el-form-item>
          <el-form-item label="环境">
            <el-radio-group v-model="form.xpayEnv">
              <el-radio :value="0">现网</el-radio>
              <el-radio :value="1">沙箱（测试用）</el-radio>
            </el-radio-group>
            <div class="form-hint">
              这个小程序的虚拟支付后台要建好和「购买设置」里一样的道具（道具 ID、价格都一致），否则用户下单会失败。
            </div>
          </el-form-item>

          <el-divider content-position="left">消息推送</el-divider>
          <el-form-item label="URL">
            <template v-if="form.appid">
              <span class="mono">https://接口域名/api/wx/message/{{ form.appid }}</span>
              <el-button link type="primary" @click="copy(`/api/wx/message/${form.appid}`)">复制路径</el-button>
            </template>
            <span v-else class="sub">填好 AppID 后显示</span>
            <div class="form-hint">
              小程序后台 → 开发管理 → 消息推送，URL 填这个地址（接口域名和 request 合法域名一样），数据格式选 JSON。
              虚拟支付的发货、退款通知都靠它。
            </div>
          </el-form-item>
          <el-form-item label="Token">
            <el-input v-model.trim="form.msgToken" placeholder="和小程序后台填的一致" />
          </el-form-item>
          <el-form-item label="EncodingAESKey">
            <el-input v-model.trim="form.msgAesKey" type="password" show-password autocomplete="new-password" :placeholder="keyHolder(editing?.msgAesKey)" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.form-hint {
  width: 100%;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.sub {
  color: var(--el-text-color-secondary);
}
.swatch {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: 8px;
  border-radius: 50%;
  vertical-align: middle;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
</style>
