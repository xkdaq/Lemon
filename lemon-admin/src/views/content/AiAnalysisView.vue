<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/ai'
import { AI_SOURCE } from '@/api/ai'
import { listModules, pageBanks } from '@/api/content'
import { QuestionType, questionTypeLabel, type ExamModule, type QuestionBank } from '@/types/content'

/**
 * AI 解析：用户做完选择题点「AI解析」时由 DeepSeek 生成，每道题只生成一次，之后所有用户看到的都是这一份。
 * 这里可以修改内容、重新生成、删除（删除后下次有人打开会重新生成）。
 * 哪些题库显示「AI解析」在「题库管理」里开关；小程序里还要在「小程序管理」里打开；DeepSeek API Key、模型、每人每天限额在「系统参数」里设置。
 */
const router = useRouter()

const query = reactive({
  pageNum: 1,
  pageSize: 20,
  moduleId: undefined as number | undefined,
  bankId: undefined as number | undefined,
  source: undefined as number | undefined,
  doubt: false,
  sort: 'updated',
  keyword: '',
})
const list = ref<api.AiRow[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<api.AiRow[]>([])

async function load() {
  loading.value = true
  try {
    const res = await api.pageAi({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      moduleId: query.moduleId,
      bankId: query.bankId,
      source: query.source,
      doubt: query.doubt ? 1 : undefined,
      sort: query.sort,
      keyword: query.keyword.trim() || undefined,
    })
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

// ---- 模块 / 题库 ----
const modules = ref<ExamModule[]>([])
const banks = ref<QuestionBank[]>([])
const bankLoading = ref(false)

async function searchBanks(keyword = '') {
  bankLoading.value = true
  try {
    const res = await pageBanks({ pageNum: 1, pageSize: 50, moduleId: query.moduleId, keyword: keyword.trim() || undefined })
    banks.value = res.list
  } finally {
    bankLoading.value = false
  }
}

function onModuleChange() {
  query.bankId = undefined
  banks.value = []
  search()
}

onMounted(async () => {
  load()
  modules.value = await listModules()
})

// ---- 编辑 ----
const editing = ref<api.AiDetail | null>(null)
const editLoading = ref(false)
const form = reactive({ content: '', doubt: 0 })
const saving = ref(false)
const generating = ref(false)
const dirty = computed(() => !!editing.value && form.content !== (editing.value.content ?? ''))

async function openEdit(questionId: number) {
  editLoading.value = true
  try {
    setDetail(await api.getAi(questionId))
  } finally {
    editLoading.value = false
  }
}

function setDetail(d: api.AiDetail) {
  editing.value = d
  form.content = d.content ?? ''
  form.doubt = d.doubt ?? 0
}

/** 按题目 ID 打开：可以给还没生成过的题先生成 */
async function openByQuestion() {
  const { value } = await ElMessageBox.prompt('输入题目 ID（在题目搜索里可以看到）', '按题目查看 / 生成', {
    inputPattern: /^\d{1,18}$/,
    inputErrorMessage: '题目 ID 是数字',
  })
  await openEdit(Number(value))
}

async function closeEdit() {
  if (dirty.value) {
    await ElMessageBox.confirm('修改的内容还没保存，确定关闭？', '提示', { type: 'warning', confirmButtonText: '不保存' })
  }
  editing.value = null
}

async function save() {
  const d = editing.value
  if (!d) return
  if (!form.content.trim()) {
    ElMessage.warning('解析内容不能为空')
    return
  }
  saving.value = true
  try {
    setDetail(await api.updateAi(d.questionId, form.content, form.doubt))
    ElMessage.success('已保存，用户端立即生效')
    load()
  } finally {
    saving.value = false
  }
}

async function regenerate(questionId: number, edited: boolean, fromDialog = false) {
  if (edited || (fromDialog && dirty.value)) {
    await ElMessageBox.confirm('重新生成会覆盖现在的内容（包括人工修改过的），确定吗？', '重新生成', {
      type: 'warning',
      confirmButtonText: '重新生成',
    })
  }
  generating.value = true
  try {
    const d = await api.regenerateAi(questionId)
    ElMessage.success('已重新生成')
    if (fromDialog) setDetail(d)
    load()
  } finally {
    generating.value = false
  }
}

async function remove(rows: api.AiRow[]) {
  if (!rows.length) return
  const msg = rows.length === 1 ? `删除题目 #${rows[0].questionId} 的 AI 解析？` : `删除选中的 ${rows.length} 条 AI 解析？`
  await ElMessageBox.confirm(`${msg}下次有用户打开时会重新生成（产生费用）。`, '删除 AI 解析', {
    type: 'warning',
    confirmButtonText: '删除',
    confirmButtonClass: 'el-button--danger',
  })
  await api.deleteAi(rows.map((r) => r.questionId))
  ElMessage.success('已删除')
  if (rows.length >= list.value.length && query.pageNum > 1) query.pageNum--
  load()
}

function toQuestion(questionId: number) {
  router.push({ name: 'questions', query: { questionId } })
}

function answerText(d: api.AiDetail) {
  if (d.questionType === QuestionType.JUDGE) {
    return d.options.find((o) => o.key === d.answer)?.content ?? d.answer
  }
  return d.answer
}

const R = (r: unknown) => r as api.AiRow
const day = (t: string) => t.slice(0, 10)
const hm = (t: string) => t.slice(11, 16)
/** 点一行打开编辑；点勾选框那一格不算 */
function onRowClick(r: unknown, column: { type?: string } | null) {
  if (column?.type === 'selection') return
  openEdit(R(r).questionId)
}
</script>

<template>
  <div class="page-card">
    <el-alert type="info" :closable="false" show-icon style="margin-bottom: 14px">
      <template #title>
        用户做完选择题点「AI解析」时由 DeepSeek 生成，<b>每道题只生成一次</b>，之后所有用户看到的都是这里的内容，修改后立即生效。
        哪些题库显示在「题库管理」里开关；小程序里显不显示在「小程序管理」里按小程序开关（默认关）；API Key、模型、每人每天限额在「系统参数」里设置（ai. 开头）。
      </template>
    </el-alert>

    <div class="toolbar">
      <el-button type="danger" plain :disabled="!selected.length" @click="remove(selected)">
        删除{{ selected.length ? `（${selected.length}）` : '' }}
      </el-button>
      <el-button @click="openByQuestion">按题目查看 / 生成</el-button>
      <div class="spacer" />
      <el-select v-model="query.moduleId" placeholder="全部模块" clearable style="width: 120px" @change="onModuleChange">
        <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
      </el-select>
      <el-select
        v-model="query.bankId"
        placeholder="全部题库"
        clearable
        filterable
        remote
        :remote-method="searchBanks"
        :loading="bankLoading"
        style="width: 220px"
        @visible-change="(v: boolean) => v && !banks.length && searchBanks()"
        @change="search"
      >
        <el-option v-for="b in banks" :key="b.id" :label="b.name" :value="b.id" />
      </el-select>
      <el-select v-model="query.source" placeholder="全部来源" clearable style="width: 120px" @change="search">
        <el-option label="AI 生成" :value="AI_SOURCE.AI" />
        <el-option label="人工修改过" :value="AI_SOURCE.EDITED" />
      </el-select>
      <el-select v-model="query.sort" style="width: 130px" @change="search">
        <el-option label="按更新时间" value="updated" />
        <el-option label="按查看次数" value="views" />
      </el-select>
      <el-tooltip content="AI 认为题库的标准答案可能有误（不会展示给用户），建议核对题目" placement="top">
        <el-checkbox v-model="query.doubt" border @change="search">只看答案存疑</el-checkbox>
      </el-tooltip>
      <el-input v-model="query.keyword" placeholder="题目 ID / 题干 / 解析内容" clearable style="width: 240px" @keyup.enter="search" @clear="search">
        <template #append>
          <el-button icon="Search" @click="search" />
        </template>
      </el-input>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行打开编辑 -->
    <el-table
      v-loading="loading"
      :data="list"
      row-key="id"
      table-layout="auto"
      class="ai-table"
      row-class-name="clickable"
      @selection-change="(rows: api.AiRow[]) => (selected = rows)"
      @row-click="onRowClick"
    >
      <el-table-column type="selection" width="40" />
      <el-table-column label="题目">
        <template #default="{ row: r }">
          <div class="q">
            <div class="clamp2">
              <el-tag v-if="R(r).questionType" size="small" effect="plain" class="qtype">{{ questionTypeLabel[R(r).questionType!] }}</el-tag>
              #{{ R(r).questionId }}
              <template v-if="R(r).questionExists">{{ R(r).stemText }}</template>
              <span v-else class="muted">题目已被删除</span>
            </div>
            <div class="sub clamp1">{{ [R(r).bankName, R(r).chapterName].filter(Boolean).join(' / ') || '-' }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="AI 解析">
        <template #default="{ row: r }">
          <div class="analysis">
            <div class="content-preview">{{ R(r).content }}</div>
            <div class="tags">
              <el-tag v-if="R(r).source === AI_SOURCE.EDITED" type="success" size="small">人工修改</el-tag>
              <el-tag v-else type="info" size="small">AI 生成</el-tag>
              <el-tag v-if="R(r).doubt === 1" type="warning" size="small">答案存疑</el-tag>
              <span class="sub nowrap">查看 {{ R(r).viewCount }} 次</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="更新时间">
        <template #default="{ row: r }">
          <div class="nowrap" :title="R(r).updatedAt">{{ day(R(r).updatedAt) }}</div>
          <div class="sub nowrap">{{ hm(R(r).updatedAt) }}</div>
          <div v-if="R(r).editedBy" class="sub by" :title="R(r).editedBy ?? ''">{{ R(r).editedBy }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="152" align="right">
        <template #default="{ row: r }">
          <div class="ops" @click.stop>
            <el-button link type="primary" @click.stop="openEdit(R(r).questionId)">编辑</el-button>
            <el-button
              link
              type="primary"
              :disabled="!R(r).questionExists || generating"
              @click.stop="regenerate(R(r).questionId, R(r).source === AI_SOURCE.EDITED)"
            >重新生成</el-button>
            <el-button link class="muted-danger" @click.stop="remove([R(r)])">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      :page-sizes="[10, 20, 50, 100]"
      layout="total, prev, pager, next, sizes, jumper"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
      @size-change="search"
    />

    <el-dialog
      :model-value="!!editing"
      :title="editing ? `AI 解析 · 题目 #${editing.questionId}` : ''"
      width="960px"
      top="6vh"
      :close-on-click-modal="false"
      :before-close="(done: () => void) => closeEdit().then(done).catch(() => undefined)"
    >
      <div v-if="editing" v-loading="generating" element-loading-text="AI 正在生成，一般 10~30 秒…" class="edit-grid">
        <div class="question-col">
          <div class="sub">{{ [editing.bankName, editing.chapterName].filter(Boolean).join(' / ') }}</div>
          <div class="q-head">
            <el-tag size="small" effect="plain">{{ questionTypeLabel[editing.questionType] }}</el-tag>
            <el-button link type="primary" size="small" @click="toQuestion(editing.questionId)">编辑题目</el-button>
          </div>
          <!-- 题干是保存时经过白名单过滤的富文本 -->
          <div class="stem" v-html="editing.stem" />
          <div v-for="o in editing.options" :key="o.key" class="option" :class="{ right: (editing.answer ?? '').includes(o.key) }">
            <b>{{ o.key }}.</b> {{ o.content }}
          </div>
          <div class="answer">标准答案：<b>{{ answerText(editing) }}</b></div>
          <el-collapse v-if="editing.analysis">
            <el-collapse-item title="题库自带的解析" name="a">
              <div class="stem" v-html="editing.analysis" />
            </el-collapse-item>
          </el-collapse>
        </div>
        <div class="content-col">
          <template v-if="editing.id">
            <div class="meta sub">
              {{ editing.source === AI_SOURCE.EDITED ? `人工修改${editing.editedBy ? `（${editing.editedBy}）` : ''}` : `AI 生成（${editing.model ?? '-'}）` }}
              · 查看 {{ editing.viewCount ?? 0 }} 次 · {{ editing.updatedAt }}
            </div>
            <el-input
              v-model="form.content"
              type="textarea"
              :autosize="{ minRows: 16, maxRows: 26 }"
              maxlength="5000"
              show-word-limit
              placeholder="解析内容（纯文本，换行分段）"
            />
            <el-checkbox v-if="editing.doubt === 1 || form.doubt === 1" v-model="form.doubt" :true-value="1" :false-value="0" style="margin-top: 8px">
              AI 认为标准答案可能有误（核对后可去掉，用户看不到这个标记）
            </el-checkbox>
          </template>
          <el-empty v-else description="这道题还没有 AI 解析">
            <el-button type="primary" :loading="generating" @click="regenerate(editing.questionId, false, true)">生成 AI 解析</el-button>
          </el-empty>
        </div>
      </div>
      <div v-else-if="editLoading" v-loading="true" style="height: 200px" />
      <template #footer>
        <template v-if="editing?.id">
          <el-button :loading="generating" @click="regenerate(editing.questionId, editing.source === AI_SOURCE.EDITED, true)">重新生成</el-button>
          <el-button @click="closeEdit().catch(() => undefined)">取消</el-button>
          <el-button type="primary" :loading="saving" :disabled="generating" @click="save">保存</el-button>
        </template>
        <el-button v-else @click="editing = null">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}
.spacer {
  flex: 1;
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.muted {
  color: var(--admin-muted);
}
/* 多行省略：允许换行计算，所以不会把列撑宽 */
.clamp1,
.clamp2 {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.clamp1 {
  -webkit-line-clamp: 1;
}
.clamp2 {
  -webkit-line-clamp: 2;
  line-height: 1.6;
}
.q {
  min-width: 140px;
}
.qtype {
  margin-right: 4px;
  vertical-align: 1px;
}
.analysis {
  min-width: 160px;
}
.content-preview {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  white-space: pre-wrap;
  word-break: break-all;
  line-height: 1.6;
  color: var(--admin-ink);
}
.tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 4px;
}
.by {
  max-width: 90px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
.ai-table :deep(.clickable) {
  cursor: pointer;
}
.ai-table :deep(td.el-table__cell) {
  padding: 10px 0;
  vertical-align: top;
}
.edit-grid {
  display: grid;
  grid-template-columns: 1fr 1.2fr;
  gap: 20px;
  min-height: 300px;
}
.question-col {
  max-height: 68vh;
  overflow-y: auto;
  padding-right: 6px;
}
.q-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 6px 0;
}
.stem {
  line-height: 1.7;
}
.stem :deep(img) {
  max-width: 100%;
}
.option {
  margin-top: 6px;
  padding: 6px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  line-height: 1.6;
}
.option.right {
  background: var(--el-color-success-light-9);
  color: var(--el-color-success-dark-2);
}
.answer {
  margin: 10px 0;
}
.meta {
  margin-bottom: 8px;
}
</style>
