<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import Sortable from 'sortablejs'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type TableInstance } from 'element-plus'
import * as api from '@/api/content'
import { useContentTree } from '@/composables/useContentTree'
import { BankType, bankTypeLabel, type BankCategory, type ExamModule, type QuestionBank } from '@/types/content'

const router = useRouter()
const { reload: reloadTree } = useContentTree()
const modules = ref<ExamModule[]>([])
const moduleName = (id: number) => modules.value.find((m) => m.id === id)?.name ?? '-'
/** 全部分类（各模块），筛选和表单里按模块过滤 */
const categories = ref<BankCategory[]>([])
const categoriesOf = (moduleId?: number) => categories.value.filter((c) => c.moduleId === moduleId)
const categoryName = (id: number | null) => (id ? categories.value.find((c) => c.id === id)?.name ?? '-' : '未分类')

// ---- 列表 ----
const query = reactive<api.BankQuery>({ pageNum: 1, pageSize: 20 })
const list = ref<QuestionBank[]>([])
const total = ref(0)
const loading = ref(false)

/**
 * 拖动排序：选了模块、且没有按类型 / 名称筛选时可用（可再选一个分类，只排该分类内）。
 * 必须拿到该模块 / 分类的全部题库（不分页）整体重排，避免与看不到的题库序号冲突。
 */
const canSort = computed(() => !!query.moduleId && !query.type && !query.keyword?.trim())
const tableRef = ref<TableInstance>()
let sortable: Sortable | null = null

async function load() {
  loading.value = true
  try {
    const res = await api.pageBanks(canSort.value ? { ...query, pageNum: 1, pageSize: 200 } : query)
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
  await nextTick()
  setupSortable()
}

function setupSortable() {
  sortable?.destroy()
  sortable = null
  const tbody = tableRef.value?.$el.querySelector('.el-table__body-wrapper tbody') as HTMLElement | null
  if (!canSort.value || !tbody) return
  sortable = Sortable.create(tbody, {
    handle: '.drag-handle',
    animation: 150,
    onEnd: async ({ oldIndex, newIndex, item, from }) => {
      if (oldIndex == null || newIndex == null || oldIndex === newIndex) return
      // 先把 Sortable 移动过的 DOM 还原，再改数据，交给 Vue 按新顺序重新渲染
      from.removeChild(item)
      from.insertBefore(item, from.children[oldIndex] ?? null)
      const rows = [...list.value]
      rows.splice(newIndex, 0, rows.splice(oldIndex, 1)[0])
      list.value = rows
      try {
        await api.sortBanks(rows.map((b) => b.id))
        ElMessage.success('排序已保存，用户端同步生效')
      } finally {
        load()
      }
    },
  })
}

onBeforeUnmount(() => sortable?.destroy())

function search() {
  query.pageNum = 1
  load()
}

function onModuleChange() {
  query.categoryId = undefined
  search()
}

onMounted(async () => {
  ;[modules.value, categories.value] = await Promise.all([api.listModules(), api.listCategories()])
  load()
})

// ---- 编辑弹窗 ----
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const emptyForm = (): api.BankSave => ({
  moduleId: query.moduleId ?? modules.value[0]?.id ?? 0,
  categoryId: query.categoryId || null,
  name: '',
  type: BankType.COURSE,
  cover: '',
  intro: '',
  sort: 0,
  status: 1,
  aiAnalysis: 0,
})
const form = reactive<api.BankSave>(emptyForm())

function openDialog(row?: QuestionBank) {
  editingId.value = row?.id ?? null
  Object.assign(form, row
    ? { moduleId: row.moduleId, categoryId: row.categoryId, name: row.name, type: row.type, cover: row.cover, intro: row.intro, sort: row.sort, status: row.status, aiAnalysis: row.aiAnalysis ?? 0 }
    : emptyForm())
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate()
  if (editingId.value) {
    await api.updateBank(editingId.value, form)
  } else {
    await api.createBank(form)
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  load()
  reloadTree()
}

/** 进入题库工作台：左侧目录、右侧题目 */
function enter(row: QuestionBank) {
  router.push(`/content/banks/${row.id}`)
}

const R = (r: unknown) => r as QuestionBank
/** 点一行进入题库；拖动排序、AI 开关那两格不算 */
function onRowClick(r: unknown, column: { columnKey?: string } | null) {
  if (column?.columnKey === 'drag' || column?.columnKey === 'ai') return
  enter(R(r))
}

/** 列表里直接开关 AI 解析 */
async function toggleAi(row: QuestionBank, on: boolean) {
  const v = on ? 1 : 0
  await api.updateBankAi(row.id, v)
  row.aiAnalysis = v
  ElMessage.success(on ? '已开启 AI 解析' : '已关闭 AI 解析')
}

async function toggleStatus(row: QuestionBank) {
  await api.updateBankStatus(row.id, row.status === 1 ? 0 : 1)
  load()
}

async function remove(row: QuestionBank) {
  await ElMessageBox.confirm(`确定删除题库「${row.name}」吗？`, '提示', { type: 'warning' })
  await api.deleteBank(row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-select v-model="query.moduleId" placeholder="全部模块" clearable style="width: 140px" @change="onModuleChange">
        <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
      </el-select>
      <el-select v-model="query.categoryId" placeholder="全部分类" clearable :disabled="!query.moduleId" style="width: 140px" @change="search">
        <el-option v-for="c in categoriesOf(query.moduleId)" :key="c.id" :label="c.name" :value="c.id" />
        <el-option label="未分类" :value="0" />
      </el-select>
      <el-select v-model="query.type" placeholder="全部类型" clearable style="width: 140px" @change="search">
        <el-option label="科目型" :value="BankType.COURSE" />
        <el-option label="试卷型" :value="BankType.PAPER" />
      </el-select>
      <el-input v-model="query.keyword" placeholder="题库名称" clearable style="width: 200px" @keyup.enter="search" @clear="search" />
      <el-button icon="Search" @click="search">查询</el-button>
      <span class="sort-tip">{{ canSort ? '拖动左侧 ⠿ 调整顺序，用户端按此顺序展示' : '选择模块后可拖动排序' }}</span>
      <span class="spacer" />
      <el-button type="primary" icon="Plus" @click="openDialog()">新建题库</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行进入题库 -->
    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="list"
      row-key="id"
      table-layout="auto"
      class="bank-table"
      row-class-name="clickable"
      @row-click="onRowClick"
    >
      <el-table-column v-if="canSort" column-key="drag" width="40" align="center">
        <template #default>
          <el-icon class="drag-handle" title="拖动排序" @click.stop><Rank /></el-icon>
        </template>
      </el-table-column>
      <el-table-column label="题库">
        <template #default="{ row: r }">
          <a class="name" :title="R(r).name" @click.stop="enter(R(r))">{{ R(r).name }}</a>
          <div class="meta">
            <el-tag :type="R(r).status === 1 ? 'success' : 'info'" size="small">{{ R(r).status === 1 ? '上架' : '下架' }}</el-tag>
            <span class="sub nowrap">#{{ R(r).id }} · 排序 {{ R(r).sort }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="模块 / 分类">
        <template #default="{ row: r }">
          <div class="mc">{{ moduleName(R(r).moduleId) }}</div>
          <div class="sub mc" :class="{ muted: !R(r).categoryId }">{{ categoryName(R(r).categoryId) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="类型 / 题量">
        <template #default="{ row: r }">
          <el-tag :type="R(r).type === BankType.COURSE ? 'primary' : 'warning'" size="small">{{ bankTypeLabel[R(r).type] }}</el-tag>
          <div class="sub nowrap">{{ R(r).questionCount }} 题</div>
        </template>
      </el-table-column>
      <el-table-column column-key="ai" align="center">
        <template #header>
          <el-tooltip content="开启后，用户做完这个题库的选择题可以点「AI解析」" placement="top">
            <span class="nowrap">AI 解析</span>
          </el-tooltip>
        </template>
        <template #default="{ row: r }">
          <el-switch :model-value="R(r).aiAnalysis === 1" size="small" @change="(v: string | number | boolean) => toggleAi(R(r), !!v)" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="176" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click.stop="enter(R(r))">进入</el-button>
            <el-button link type="primary" @click.stop="openDialog(R(r))">编辑</el-button>
            <el-button link type="primary" @click.stop="toggleStatus(R(r))">{{ R(r).status === 1 ? '下架' : '上架' }}</el-button>
            <el-button link class="muted-danger" @click.stop="remove(R(r))">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-if="!canSort"
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      layout="total, sizes, prev, pager, next"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
      @size-change="search"
    />

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑题库' : '新建题库'" width="520px">
      <el-form ref="formRef" :model="form" label-width="90px">
        <el-form-item label="所属模块" prop="moduleId" :rules="{ required: true, message: '请选择模块' }">
          <el-select v-model="form.moduleId" @change="form.categoryId = null">
            <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属分类">
          <el-select v-model="form.categoryId" placeholder="未分类" clearable :empty-values="[null, undefined]" :value-on-clear="null">
            <el-option v-for="c in categoriesOf(form.moduleId)" :key="c.id" :label="c.status === 1 ? c.name : `${c.name}（已下架）`" :value="c.id" />
          </el-select>
          <div class="tip">分类在「模块管理 → 分类」里新增；不选则归入“其他”</div>
        </el-form-item>
        <el-form-item label="题库名称" prop="name" :rules="{ required: true, message: '请输入名称' }">
          <el-input v-model="form.name" maxlength="64" />
        </el-form-item>
        <el-form-item label="题库类型">
          <el-radio-group v-model="form.type" :disabled="!!editingId">
            <el-radio :value="BankType.COURSE">科目型（题库 → 科目 → 章节）</el-radio>
            <el-radio :value="BankType.PAPER">试卷型（题库 → 试卷）</el-radio>
          </el-radio-group>
          <div v-if="editingId" class="tip">类型创建后不可修改</div>
        </el-form-item>
        <el-form-item label="封面">
          <el-input v-model="form.cover" placeholder="图片 URL（文件上传在 M2 接入）" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.intro" type="textarea" :rows="3" maxlength="500" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
        </el-form-item>
        <el-form-item label="AI 解析">
          <el-switch v-model="form.aiAnalysis" :active-value="1" :inactive-value="0" />
          <span class="form-hint">开启后，用户做完本题库的选择题可以点「AI解析」</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.form-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sort-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.drag-handle {
  cursor: move;
  color: var(--el-text-color-secondary);
  font-size: 16px;
}
.drag-handle:hover {
  color: var(--el-color-primary);
}
:deep(.sortable-ghost) {
  background: var(--el-color-primary-light-9);
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* 名称最多两行，允许换行计算，不会把列撑宽 */
.name {
  min-width: 140px;
  font-weight: 500;
  color: var(--admin-ink);
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
  cursor: pointer;
}
.name:hover {
  color: var(--el-color-primary);
  text-decoration: underline;
}
.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 6px;
  margin-top: 2px;
}
.mc {
  min-width: 56px;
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
.bank-table :deep(.clickable) {
  cursor: pointer;
}
.bank-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.muted {
  color: var(--el-text-color-placeholder);
}
.tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  width: 100%;
}
</style>
