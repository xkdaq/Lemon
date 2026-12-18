<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import * as api from '@/api/access'
import { listModules } from '@/api/content'
import type { ExamModule } from '@/types/content'

/**
 * 激活码：一个码激活一个模块（模块下所有题库都能刷），只能用一次。
 * 有效期两种：激活后有效 N 天，或到某个固定日期为止；同一模块没到期再激活会顺延。
 */
const modules = ref<ExamModule[]>([])
const batches = ref<string[]>([])
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: '',
  moduleId: undefined as number | undefined,
  status: undefined as number | undefined,
  batchName: undefined as string | undefined,
})
const list = ref<api.ActivationCode[]>([])
const total = ref(0)
const loading = ref(false)

const STATUS: Record<number, { label: string; type: 'success' | 'info' | 'danger' }> = {
  0: { label: '未使用', type: 'success' },
  1: { label: '已使用', type: 'info' },
  2: { label: '已作废', type: 'danger' },
}

function filters() {
  return {
    keyword: query.keyword.trim() || undefined,
    moduleId: query.moduleId,
    status: query.status,
    batchName: query.batchName || undefined,
  }
}

async function load() {
  loading.value = true
  try {
    const res = await api.pageCodes({ pageNum: query.pageNum, pageSize: query.pageSize, ...filters() })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

onMounted(async () => {
  ;[modules.value, batches.value] = await Promise.all([listModules(), api.listBatches()])
  load()
})

const validityText = (c: api.ActivationCode) =>
  c.validityType === 1 ? `激活后 ${c.validDays} 天` : `至 ${c.expireAt?.slice(0, 10)}`

const router = useRouter()
const R = (r: unknown) => r as api.ActivationCode
const day = (t: string | null) => (t ? t.slice(0, 10) : '-')
/** 激活码下面那行：批次 + 生成日期，完整内容放在提示里 */
const codeTip = (c: api.ActivationCode) => `${c.batchName ? `批次：${c.batchName}\n` : ''}生成时间：${c.createdAt}\n点击激活码复制`
const userName = (u: api.UserBrief) => u.nickname || u.username || `ID ${u.id}`
const userTip = (u: api.UserBrief) => `${u.nickname ?? ''}（${u.username ?? ''}）${u.phone ? ' ' + u.phone : ''}`
const openUser = (u: api.UserBrief) => router.push({ name: 'appUserDetail', params: { id: u.id } })

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

async function voidCode(c: api.ActivationCode) {
  await ElMessageBox.confirm(`作废后激活码 ${c.code} 不能再使用，确定吗？`, '作废激活码', { type: 'warning', confirmButtonText: '作废' })
  await api.voidCode(c.id)
  ElMessage.success('已作废')
  load()
}

async function exportCsv() {
  await api.exportCodes(filters())
}

// ---------- 生成 ----------
const genVisible = ref(false)
const genFormRef = ref<FormInstance>()
const genForm = reactive({
  moduleId: undefined as number | undefined,
  count: 10,
  validityType: 1,
  validDays: 365,
  expireDate: '' as string,
  batchName: '',
})
const genRules: FormRules = {
  moduleId: [{ required: true, message: '请选择模块' }],
  count: [{ required: true, message: '请填写数量' }],
}
const generating = ref(false)
const generated = ref<{ codes: string[]; moduleName: string; validity: string; batchName: string } | null>(null)

function openGenerate() {
  genForm.moduleId = query.moduleId ?? modules.value.find((m) => m.free !== 1)?.id
  genVisible.value = true
}

const disabledPast = (d: Date) => d.getTime() < new Date(new Date().toDateString()).getTime()

async function doGenerate() {
  await genFormRef.value?.validate()
  if (genForm.validityType === 2 && !genForm.expireDate) return ElMessage.warning('请选择到期日期')
  generating.value = true
  try {
    const { codes } = await api.generateCodes({
      moduleId: genForm.moduleId!,
      count: genForm.count,
      validityType: genForm.validityType,
      validDays: genForm.validityType === 1 ? genForm.validDays : undefined,
      expireDate: genForm.validityType === 2 ? genForm.expireDate : undefined,
      batchName: genForm.batchName.trim() || undefined,
    })
    generated.value = {
      codes,
      moduleName: modules.value.find((m) => m.id === genForm.moduleId)?.name ?? '',
      validity: genForm.validityType === 1 ? `激活后 ${genForm.validDays} 天` : `至 ${genForm.expireDate}`,
      batchName: genForm.batchName.trim(),
    }
    genVisible.value = false
    batches.value = await api.listBatches()
    search()
  } finally {
    generating.value = false
  }
}

const generatedText = computed(() => generated.value?.codes.join('\n') ?? '')

/** 下载刚生成的码（本地生成 CSV，不再请求后端） */
function downloadGenerated() {
  const g = generated.value
  if (!g) return
  const rows = ['激活码,模块,有效期,批次', ...g.codes.map((c) => [c, g.moduleName, g.validity, g.batchName].join(','))]
  const blob = new Blob(['﻿' + rows.join('\n')], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `激活码-${g.moduleName}-${g.codes.length}个.csv`
  a.click()
  URL.revokeObjectURL(a.href)
}

const queryBatch = (q: string, cb: (items: { value: string }[]) => void) =>
  cb(batches.value.filter((b) => !q || b.includes(q)).map((value) => ({ value })))
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="激活码 / 使用者手机号 / 用户名" clearable style="width: 240px" @keyup.enter="search" @clear="search" />
      <el-select v-model="query.moduleId" placeholder="全部模块" clearable style="width: 130px" @change="search">
        <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
      </el-select>
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 120px" @change="search">
        <el-option v-for="(s, k) in STATUS" :key="k" :label="s.label" :value="Number(k)" />
      </el-select>
      <el-select v-model="query.batchName" placeholder="全部批次" clearable filterable style="width: 160px" @change="search">
        <el-option v-for="b in batches" :key="b" :label="b" :value="b" />
      </el-select>
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="spacer" />
      <el-button icon="Download" @click="exportCsv">导出</el-button>
      <el-button type="primary" icon="Plus" @click="openGenerate">生成激活码</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="list" table-layout="auto" class="code-table">
      <el-table-column label="激活码">
        <template #default="{ row: r }">
          <div class="code-line">
            <span class="code" title="点击复制" @click="copy(R(r).code)">{{ R(r).code }}</span>
            <el-tag :type="STATUS[R(r).status]?.type" size="small">{{ STATUS[R(r).status]?.label }}</el-tag>
          </div>
          <div class="sub clamp1" :title="codeTip(R(r))">
            {{ R(r).batchName ? `${R(r).batchName} · ` : '' }}{{ day(R(r).createdAt) }} 生成
          </div>
        </template>
      </el-table-column>
      <el-table-column label="模块">
        <template #default="{ row: r }">
          <div class="nowrap">{{ R(r).moduleName || '-' }}</div>
          <div class="sub nowrap">{{ validityText(R(r)) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="使用者">
        <template #default="{ row: r }">
          <div v-if="R(r).user" class="who" :title="userTip(R(r).user!)">
            <a class="name" @click="openUser(R(r).user!)">{{ userName(R(r).user!) }}</a>
            <div class="sub nowrap">{{ R(r).user!.phone || R(r).user!.username || `ID ${R(r).user!.id}` }}</div>
          </div>
          <span v-else class="sub">—</span>
        </template>
      </el-table-column>
      <el-table-column label="激活 / 到期">
        <template #default="{ row: r }">
          <template v-if="R(r).usedAt || R(r).accessUntil">
            <div class="nowrap" :title="`激活时间 ${R(r).usedAt ?? '-'}`">{{ day(R(r).usedAt) }}</div>
            <div class="sub nowrap" :title="`模块到期 ${R(r).accessUntil ?? '-'}`">到期 {{ day(R(r).accessUntil) }}</div>
          </template>
          <span v-else class="sub">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="96" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click="copy(R(r).code)">复制</el-button>
            <el-button v-if="R(r).status === 0" link class="muted-danger" @click="voidCode(R(r))">作废</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      layout="total, sizes, prev, pager, next"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
      @size-change="search"
    />

    <!-- 生成 -->
    <el-dialog v-model="genVisible" title="生成激活码" width="480px">
      <el-form ref="genFormRef" :model="genForm" :rules="genRules" label-width="90px">
        <el-form-item label="模块" prop="moduleId">
          <el-select v-model="genForm.moduleId" placeholder="选择模块" style="width: 100%">
            <el-option v-for="m in modules" :key="m.id" :label="m.free === 1 ? `${m.name}（免费，不需要激活码）` : m.name" :value="m.id" :disabled="m.free === 1" />
          </el-select>
        </el-form-item>
        <el-form-item label="数量" prop="count">
          <el-input-number v-model="genForm.count" :min="1" :max="1000" />
        </el-form-item>
        <el-form-item label="有效期">
          <el-radio-group v-model="genForm.validityType">
            <el-radio :value="1">激活后有效天数</el-radio>
            <el-radio :value="2">到固定日期</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="genForm.validityType === 1" label="天数">
          <el-input-number v-model="genForm.validDays" :min="1" :max="3650" />
          <span class="hint">从用户激活那天开始算</span>
        </el-form-item>
        <el-form-item v-else label="到期日期">
          <el-date-picker v-model="genForm.expireDate" type="date" value-format="YYYY-MM-DD" :disabled-date="disabledPast" placeholder="到这一天 23:59 为止" />
        </el-form-item>
        <el-form-item label="批次备注">
          <el-autocomplete v-model="genForm.batchName" :fetch-suggestions="queryBatch" maxlength="64" placeholder="如：闲鱼 11 月（选填，方便筛选）" style="width: 100%" />
        </el-form-item>
        <div class="hint block">同一个模块还没到期时再激活会顺延：按天数的从当前到期日往后加，按日期的取较晚的那个。</div>
      </el-form>
      <template #footer>
        <el-button @click="genVisible = false">取消</el-button>
        <el-button type="primary" :loading="generating" @click="doGenerate">生成</el-button>
      </template>
    </el-dialog>

    <!-- 生成结果 -->
    <el-dialog :model-value="!!generated" title="激活码已生成" width="480px" @close="generated = null">
      <template v-if="generated">
        <p>「{{ generated.moduleName }}」· {{ generated.validity }} · 共 {{ generated.codes.length }} 个</p>
        <el-input :model-value="generatedText" type="textarea" :rows="10" readonly class="codes" />
      </template>
      <template #footer>
        <el-button @click="downloadGenerated">下载 CSV</el-button>
        <el-button type="primary" @click="copy(generatedText)">复制全部</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.code {
  font-family: ui-monospace, Menlo, monospace;
  cursor: pointer;
}
.code:hover {
  color: var(--el-color-primary);
}
.code-line {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.nowrap {
  white-space: nowrap;
}
/* 最多一行，多余省略；允许换行计算，所以不会把列撑宽 */
.clamp1 {
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.who {
  min-width: 0;
}
.who .name {
  display: block;
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
  color: var(--admin-ink);
  cursor: pointer;
}
.who .name:hover {
  color: var(--el-color-primary);
  text-decoration: underline;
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
.code-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.hint {
  margin-left: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.hint.block {
  margin: 0 0 0 90px;
}
.codes :deep(textarea) {
  font-family: ui-monospace, Menlo, monospace;
}
</style>
