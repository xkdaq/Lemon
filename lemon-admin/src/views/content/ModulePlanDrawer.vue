<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import * as api from '@/api/pay'
import type { ExamModule } from '@/types/content'

/**
 * 购买设置：模块能不能在小程序里买、卖哪些套餐。
 * 每个套餐要先在微信小程序后台「虚拟支付 → 基本配置 → 道具配置」建一个价格相同的道具，把道具 ID 填到这里。
 */
const emit = defineEmits<{ changed: [] }>()

const visible = ref(false)
const loading = ref(false)
const data = ref<api.ModulePlans | null>(null)
const moduleId = ref(0)

async function load() {
  loading.value = true
  try {
    data.value = await api.getModulePlans(moduleId.value)
  } finally {
    loading.value = false
  }
}

function open(m: ExamModule) {
  moduleId.value = m.id
  data.value = null
  visible.value = true
  load()
}
defineExpose({ open })

const onSaleCount = computed(() => data.value?.plans.filter((p) => p.status === 1 && !p.expired).length ?? 0)

async function togglePay(enabled: boolean) {
  if (!data.value) return
  try {
    await api.setPayEnabled(moduleId.value, enabled)
    ElMessage.success(enabled ? '已开启购买' : '已关闭购买')
    emit('changed')
  } finally {
    await load()
  }
}

// ---- 套餐弹窗 ----
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  name: '',
  priceYuan: 19.9,
  validityType: 1,
  validDays: 30 as number | undefined,
  expireDate: '' as string,
  wxProductId: '',
  status: 1,
  sort: undefined as number | undefined,
})
const rules: FormRules = {
  name: [{ required: true, message: '请填写套餐名称' }],
  priceYuan: [{ required: true, message: '请填写价格' }],
  wxProductId: [
    { required: true, message: '请填写微信道具 ID' },
    { pattern: /^[0-9A-Za-z_\-.]{1,64}$/, message: '只能包含字母、数字、下划线、横线和点' },
  ],
}

function openDialog(p?: api.Plan) {
  editingId.value = p?.id ?? null
  Object.assign(form, p
    ? { name: p.name, priceYuan: p.price / 100, validityType: p.validityType, validDays: p.validDays ?? 30,
        expireDate: p.expireDate ?? '', wxProductId: p.wxProductId, status: p.status, sort: p.sort }
    : { name: '', priceYuan: 19.9, validityType: 1, validDays: 30, expireDate: '', wxProductId: '', status: 1, sort: undefined })
  dialogVisible.value = true
}

/** 「到某日」在这一天 0 点到期，所以今天和以前的日期都不能选 */
const disabledPast = (d: Date) => d.getTime() <= new Date(new Date().toDateString()).getTime()

async function save() {
  await formRef.value?.validate()
  if (form.validityType === 2 && !form.expireDate) return ElMessage.warning('请选择到期日期')
  const body: api.PlanSave = {
    name: form.name.trim(),
    price: Math.round(form.priceYuan * 100),
    validityType: form.validityType,
    validDays: form.validityType === 1 ? form.validDays : undefined,
    expireDate: form.validityType === 2 ? form.expireDate : undefined,
    wxProductId: form.wxProductId.trim(),
    status: form.status,
    sort: form.sort,
  }
  if (editingId.value) {
    await api.updatePlan(editingId.value, body)
  } else {
    await api.createPlan(moduleId.value, body)
  }
  ElMessage.success('已保存')
  dialogVisible.value = false
  load()
}

async function toggleStatus(p: api.Plan) {
  await api.updatePlan(p.id, {
    name: p.name, price: p.price, validityType: p.validityType, validDays: p.validDays ?? undefined,
    expireDate: p.expireDate ?? undefined, wxProductId: p.wxProductId, status: p.status === 1 ? 0 : 1, sort: p.sort,
  })
  ElMessage.success(p.status === 1 ? '已下架' : '已上架')
  load()
}

async function remove(p: api.Plan) {
  await ElMessageBox.confirm(`确定删除套餐「${p.name}」吗？已有订单不受影响。`, '删除套餐', { type: 'warning' })
  await api.deletePlan(p.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-drawer v-model="visible" :title="`购买设置 · ${data?.moduleName ?? ''}`" size="760px">
    <div v-loading="loading">
      <template v-if="data">
        <el-alert v-if="data.free" type="info" :closable="false" show-icon title="这是免费模块，所有用户都能直接刷，不需要购买。" />
        <template v-else>
          <div class="switch-row">
            <span class="label">小程序内购买</span>
            <el-switch :model-value="data.payEnabled" active-text="开启" inactive-text="关闭" @change="(v) => togglePay(v as boolean)" />
            <span class="sub">
              {{ data.payEnabled ? (onSaleCount > 0 ? `用户可以在小程序里购买（${onSaleCount} 个套餐在售）` : '没有在售套餐，用户看不到购买入口') : '关闭后用户看不到购买入口，激活码不受影响' }}
            </span>
          </div>
          <el-alert type="warning" :closable="false" class="tip">
            <template #title>
              每个套餐要先在微信小程序后台「虚拟支付 → 基本配置 → 道具配置」建一个<b>价格相同</b>的道具并发布，再把道具 ID 填到这里；价格不一致用户会下单失败。
              显示这个模块的每个小程序都要建好这些道具，并在「系统 → 小程序管理」里打开它的「购买入口」，才会显示购买。
            </template>
          </el-alert>

          <div class="toolbar">
            <span class="title">套餐</span>
            <span class="spacer" />
            <el-button type="primary" icon="Plus" size="small" @click="openDialog()">新增套餐</el-button>
          </div>
          <el-table :data="data.plans" border size="small" empty-text="还没有套餐">
            <el-table-column prop="name" label="名称" min-width="120" />
            <el-table-column label="价格" width="80">
              <template #default="{ row }">¥{{ api.yuan((row as api.Plan).price) }}</template>
            </el-table-column>
            <el-table-column label="有效期" width="120">
              <template #default="{ row }">
                {{ api.validityText(row as api.Plan) }}
                <el-tag v-if="(row as api.Plan).expired" type="info" size="small">已过期</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="wxProductId" label="微信道具 ID" min-width="120" />
            <el-table-column label="状态" width="70">
              <template #default="{ row }">
                <el-tag :type="(row as api.Plan).status === 1 ? 'success' : 'info'" size="small">{{ (row as api.Plan).status === 1 ? '上架' : '下架' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="soldCount" label="已售" width="60" />
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <el-button link type="primary" @click="openDialog(row as api.Plan)">编辑</el-button>
                <el-button link type="primary" @click="toggleStatus(row as api.Plan)">{{ (row as api.Plan).status === 1 ? '下架' : '上架' }}</el-button>
                <el-button link type="danger" @click="remove(row as api.Plan)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="sub hint">「N 天」从购买时起算，没到期续费会顺延；「到某日」在该日 0 点到期（和注册赠送一致），用户还有效时买了要能延长至少 7 天才显示。排序数字越小越靠前。</div>
        </template>
      </template>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑套餐' : '新增套餐'" width="480px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" maxlength="32" placeholder="如：30 天 / 到 2027 考研结束" />
        </el-form-item>
        <el-form-item label="价格（元）" prop="priceYuan">
          <el-input-number v-model="form.priceYuan" :min="1" :max="1000" :precision="2" :step="1" />
          <div class="form-hint">必须和微信道具价格一致，最低 1 元（苹果支付的要求）</div>
        </el-form-item>
        <el-form-item label="有效期">
          <el-radio-group v-model="form.validityType">
            <el-radio :value="1">购买后 N 天</el-radio>
            <el-radio :value="2">到固定日期</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.validityType === 1" label="天数">
          <el-input-number v-model="form.validDays" :min="1" :max="3650" />
        </el-form-item>
        <el-form-item v-else label="到期日期">
          <el-date-picker v-model="form.expireDate" type="date" value-format="YYYY-MM-DD" :disabled-date="disabledPast" placeholder="这一天 0 点到期" />
        </el-form-item>
        <el-form-item label="微信道具 ID" prop="wxProductId">
          <el-input v-model="form.wxProductId" maxlength="64" placeholder="道具配置里的道具 ID" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" placeholder="不填排到最后" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.switch-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.label {
  font-weight: 600;
}
.tip {
  margin-bottom: 16px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 8px;
}
.title {
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.hint {
  margin-top: 8px;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
code {
  padding: 0 4px;
  background: var(--el-fill-color-light);
  border-radius: 3px;
}
</style>
