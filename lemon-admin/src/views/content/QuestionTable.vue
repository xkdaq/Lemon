<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, type TableInstance } from 'element-plus'
import * as api from '@/api/question'
import ChapterCascader, { type Scope } from '@/components/ChapterCascader.vue'
import QuestionEditDialog from './QuestionEditDialog.vue'
import QuestionImportDialog from './QuestionImportDialog.vue'
import { useContentTree } from '@/composables/useContentTree'
import { QuestionType, questionTypeLabel, type Question } from '@/types/content'
import { htmlToText } from '@/utils/html'

/**
 * 题目列表 + 全部操作（筛选、新建、编辑、导入导出、批量上下架 / 移动 / 删除）。
 * 题库工作台和全局题目搜索共用：范围（题库 / 科目 / 章节）由外部传入，变化时自动刷新。
 */
const props = withDefaults(defineProps<{
  /** 当前范围；undefined 表示全部题库 */
  scope?: Scope
  /** 在题库工作台内：新建 / 导入时章节只能选本题库 */
  bankId?: number
  /** 所属列显示到哪一级：bank 显示“题库 / 科目 / 章节”，chapter 只显示“科目 / 章节” */
  locationLevel?: 'bank' | 'chapter'
  /** 为 false 时不显示所属列（已进入具体章节） */
  showLocation?: boolean
}>(), { locationLevel: 'bank', showLocation: true })

/** 题目增删改、导入、移动后通知外部（刷新左侧题量） */
const emit = defineEmits<{ changed: [] }>()

const { reload: reloadTree } = useContentTree()

// ---- 筛选 ----
const filters = reactive({ type: undefined as number | undefined, status: undefined as number | undefined, keyword: '' })
const pageNum = ref(1)
const pageSize = ref(20)

const queryParams = computed(() => ({
  ...props.scope,
  type: filters.type,
  status: filters.status,
  keyword: filters.keyword.trim() || undefined,
}))

// ---- 列表 ----
const list = ref<Question[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<Question[]>([])
const tableRef = ref<TableInstance>()

async function load() {
  loading.value = true
  try {
    const res = await api.pageQuestions({ pageNum: pageNum.value, pageSize: pageSize.value, ...queryParams.value })
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  pageNum.value = 1
  load()
}

function resetFilters() {
  Object.assign(filters, { type: undefined, status: undefined, keyword: '' })
  search()
}

// 范围变化（左侧切换章节 / 顶部级联选择）时回到第一页
watch(() => JSON.stringify(props.scope ?? {}), search, { immediate: true })

function changed() {
  load()
  reloadTree()
  emit('changed')
}

const typeTag: Record<number, 'primary' | 'success' | 'warning' | 'info'> = {
  [QuestionType.SINGLE]: 'primary',
  [QuestionType.MULTIPLE]: 'success',
  [QuestionType.JUDGE]: 'warning',
  [QuestionType.SUBJECTIVE]: 'info',
}
const difficultyLabel = ['', '简单', '中等', '困难']

function location(q: Question) {
  const parts = props.locationLevel === 'bank' ? [q.bankName, q.courseName, q.chapterName] : [q.courseName, q.chapterName]
  return parts.filter(Boolean).join(' / ')
}

function answerText(q: Question) {
  if (q.type === QuestionType.SUBJECTIVE) return '—'
  if (q.type === QuestionType.JUDGE) return q.options.find((o) => o.key === q.answer)?.content ?? q.answer
  return q.answer
}

// ---- 单题操作 ----
const editDialog = ref<InstanceType<typeof QuestionEditDialog>>()
const importDialog = ref<InstanceType<typeof QuestionImportDialog>>()

const R = (r: unknown) => r as Question
/** 点一行打开编辑；点勾选框那一格不算 */
function onRowClick(r: unknown, column: { type?: string } | null) {
  if (column?.type === 'selection') return
  editDialog.value?.open(R(r).id)
}

function create() {
  editDialog.value?.open(undefined, { chapterId: props.scope?.chapterId, type: filters.type })
}

async function remove(q: Question) {
  await ElMessageBox.confirm(`确定删除题目 #${q.id} 吗？`, '提示', { type: 'warning' })
  await api.deleteQuestion(q.id)
  ElMessage.success('已删除')
  changed()
}

async function toggleStatus(q: Question) {
  await api.batchStatus([q.id], q.status === 1 ? 0 : 1)
  changed()
}

// ---- 批量操作 ----
const ids = computed(() => selected.value.map((q) => q.id))

async function batchStatus(status: number) {
  await api.batchStatus(ids.value, status)
  ElMessage.success(`已${status === 1 ? '上架' : '下架'} ${ids.value.length} 题`)
  changed()
}

async function batchDelete() {
  await ElMessageBox.confirm(`确定删除选中的 ${ids.value.length} 道题吗？`, '提示', { type: 'warning' })
  await api.batchDelete(ids.value)
  ElMessage.success('已删除')
  changed()
}

const moveVisible = ref(false)
const moveTarget = ref<number>()

function openMove() {
  moveTarget.value = undefined
  moveVisible.value = true
}

async function confirmMove() {
  if (!moveTarget.value) {
    ElMessage.warning('请选择目标章节')
    return
  }
  await api.batchMove(ids.value, moveTarget.value)
  ElMessage.success(`已移动 ${ids.value.length} 题`)
  moveVisible.value = false
  changed()
}

// ---- 导入导出 ----
function openImport() {
  importDialog.value?.open({ bankId: props.bankId ?? props.scope?.bankId, chapterId: props.scope?.chapterId })
}

const exporting = ref(false)
async function exportExcel() {
  exporting.value = true
  try {
    await api.exportQuestions(queryParams.value)
  } finally {
    exporting.value = false
  }
}

defineExpose({
  /** 打开某题的编辑框（反馈“改题”等入口用） */
  edit: (id: number) => editDialog.value?.open(id),
  reload: load,
})
</script>

<template>
  <div>
    <div class="toolbar">
      <slot name="scope" />
      <el-select v-model="filters.type" placeholder="全部题型" clearable style="width: 110px" @change="search">
        <el-option v-for="(label, code) in questionTypeLabel" :key="code" :label="label" :value="Number(code)" />
      </el-select>
      <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 100px" @change="search">
        <el-option label="上架" :value="1" />
        <el-option label="下架" :value="0" />
      </el-select>
      <el-input v-model="filters.keyword" placeholder="搜索题干" clearable style="width: 180px" @keyup.enter="search" @clear="search" />
      <el-button icon="Search" @click="search">查询</el-button>
      <el-button @click="resetFilters">重置</el-button>
    </div>

    <div class="toolbar">
      <el-button type="primary" icon="Plus" @click="create">新建题目</el-button>
      <el-button icon="Upload" @click="openImport">Excel 导入</el-button>
      <el-button icon="Download" :loading="exporting" @click="exportExcel">按筛选导出</el-button>
      <el-button link type="primary" @click="api.downloadTemplate()">下载导入模板</el-button>
      <span class="spacer" />
      <span class="total">共 {{ total }} 题</span>
    </div>

    <div v-if="selected.length" class="batch-bar">
      <span class="selected">已选 {{ selected.length }} 题</span>
      <el-button size="small" @click="batchStatus(1)">上架</el-button>
      <el-button size="small" @click="batchStatus(0)">下架</el-button>
      <el-button size="small" @click="openMove">移动到…</el-button>
      <el-button size="small" type="danger" plain @click="batchDelete">删除</el-button>
      <el-button size="small" link @click="tableRef?.clearSelection()">取消选择</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行编辑 -->
    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="list"
      row-key="id"
      table-layout="auto"
      class="q-table"
      row-class-name="clickable"
      @selection-change="(rows: Question[]) => (selected = rows)"
      @row-click="onRowClick"
    >
      <el-table-column type="selection" width="40" />
      <el-table-column label="题目">
        <template #default="{ row: r }">
          <div class="stem" :title="htmlToText(R(r).stem)">{{ htmlToText(R(r).stem) }}</div>
          <div class="meta">
            <el-tag :type="typeTag[R(r).type]" size="small">{{ questionTypeLabel[R(r).type] }}</el-tag>
            <el-tag v-if="R(r).status !== 1" type="info" size="small">已下架</el-tag>
            <span v-if="R(r).section" class="sub">{{ R(r).section }}</span>
            <span class="sub nowrap">#{{ R(r).id }}</span>
            <span v-if="R(r).type !== QuestionType.SUBJECTIVE" class="sub nowrap">答案 {{ answerText(R(r)) ?? '—' }}</span>
            <span v-if="difficultyLabel[R(r).difficulty]" class="sub nowrap">难度 {{ difficultyLabel[R(r).difficulty] }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column v-if="showLocation" label="所属">
        <template #default="{ row: r }">
          <div class="loc" :title="location(R(r))">{{ location(R(r)) }}</div>
        </template>
      </el-table-column>
      <!-- 编辑：点一行打开（题库详情页左边有章节树，表格只有 400px 左右，省掉一个按钮才放得下） -->
      <el-table-column label="操作" width="96" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click.stop="toggleStatus(R(r))">{{ R(r).status === 1 ? '下架' : '上架' }}</el-button>
            <el-button link class="muted-danger" @click.stop="remove(R(r))">删除</el-button>
          </div>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty :image-size="80" :description="filters.keyword || filters.type || filters.status != null ? '没有符合条件的题目' : '还没有题目，点“新建题目”或“Excel 导入”添加'" />
      </template>
    </el-table>

    <el-pagination
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next, jumper"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
      @size-change="search"
    />

    <QuestionEditDialog ref="editDialog" :bank-id="bankId" @saved="changed" />
    <QuestionImportDialog ref="importDialog" :bank-id="bankId" @imported="changed" />

    <el-dialog v-model="moveVisible" :title="`移动 ${selected.length} 道题`" width="480px">
      <ChapterCascader v-model="moveTarget" placeholder="选择目标章节" />
      <div class="tip">题目会追加到目标章节末尾，可以跨题库移动。</div>
      <template #footer>
        <el-button @click="moveVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmMove">移动</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  flex-wrap: wrap;
}
.total {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* 题干最多两行、所属最多两行；允许换行计算，不会把列撑宽 */
.stem,
.loc {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
  line-height: 1.5;
}
.stem {
  min-width: 120px;
  color: var(--admin-ink);
}
.loc {
  min-width: 80px;
}
.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 8px;
  margin-top: 4px;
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
.q-table :deep(.clickable) {
  cursor: pointer;
}
.q-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.batch-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  padding: 8px 12px;
  border-radius: 6px;
  background: var(--el-color-primary-light-9);
}
.batch-bar .el-button + .el-button {
  margin-left: 0;
}
.selected {
  color: var(--el-color-primary);
  font-size: 13px;
  margin-right: 4px;
}
.tip {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
