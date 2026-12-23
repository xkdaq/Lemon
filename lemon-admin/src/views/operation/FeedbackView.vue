<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import { getQuestion } from '@/api/question'
import { getAi, regenerateAi, type AiDetail } from '@/api/ai'
import { QuestionType, questionTypeLabel, type Question } from '@/types/content'
import QuestionEditDialog from '@/views/content/QuestionEditDialog.vue'

const query = reactive({ pageNum: 1, pageSize: 20, type: undefined as number | undefined, status: 0 as number | undefined })
const list = ref<api.Feedback[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageFeedback(query)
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

onMounted(load)

// ---- 处理 ----
const dialogVisible = ref(false)
const current = ref<api.Feedback | null>(null)
const form = reactive({ reply: '', status: 1 })
const saving = ref(false)
/** 纠错的题目原样展示：题干、选项、答案、解析，以及 AI 解析（有的话） */
const question = ref<Question | null>(null)
const ai = ref<AiDetail | null>(null)
const questionLoading = ref(false)
const questionMissing = ref(false)
const regenerating = ref(false)

/** 后端对已删除题目的 stemText 固定返回这句 */
const DELETED = '该题已被删除'
const QUICK_REPLIES = ['已修改，感谢指正！', '经核对，原答案没有问题。']

function openHandle(row: api.Feedback) {
  current.value = row
  Object.assign(form, { reply: row.reply ?? '', status: 1 })
  question.value = null
  ai.value = null
  questionMissing.value = false
  dialogVisible.value = true
  if (row.questionId) {
    loadQuestion(row.questionId)
  }
}

async function loadQuestion(id: number) {
  // 列表里已经标了删除的不再请求，免得弹“题目不存在”
  if (current.value?.stemText === DELETED) {
    questionMissing.value = true
    return
  }
  questionLoading.value = true
  try {
    const [q, a] = await Promise.all([getQuestion(id), getAi(id).catch(() => null)])
    if (current.value?.questionId !== id) return
    question.value = q
    ai.value = a?.id ? a : null
  } catch {
    if (current.value?.questionId === id) questionMissing.value = true
  } finally {
    questionLoading.value = false
  }
}

const questionPath = computed(() => {
  const q = question.value
  return q ? [q.bankName, q.courseName, q.chapterName].filter(Boolean).join(' / ') : ''
})
const isSubjective = computed(() => question.value?.type === QuestionType.SUBJECTIVE)
const isRight = (key: string) => (question.value?.answer ?? '').includes(key)
/** 判断题答案显示选项文字（正确 / 错误） */
const answerText = computed(() => {
  const q = question.value
  if (!q?.answer) return ''
  if (q.type === QuestionType.JUDGE) return q.options.find((o) => o.key === q.answer)?.content ?? q.answer
  return q.answer
})

async function save() {
  saving.value = true
  try {
    await api.handleFeedback(current.value!.id, { reply: form.reply.trim() || undefined, status: form.status })
    ElMessage.success('已保存')
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

// ---- 改题：就地打开题目编辑，保存后刷新弹窗里的题目 ----
const editDialog = ref<InstanceType<typeof QuestionEditDialog>>()

function editQuestion(questionId: number) {
  editDialog.value?.open(questionId)
}

function onQuestionSaved() {
  if (dialogVisible.value && current.value?.questionId) {
    loadQuestion(current.value.questionId)
  }
  load()
}

/** 改了答案后 AI 解析不会自动更新，可以在这里重新生成 */
async function regenerate() {
  const q = question.value
  if (!q) return
  await ElMessageBox.confirm('按现在的题目和答案重新生成 AI 解析，会覆盖原来的内容（包括人工修改过的），一般 10~30 秒。确定吗？', '重新生成 AI 解析', {
    type: 'warning',
    confirmButtonText: '重新生成',
  })
  regenerating.value = true
  try {
    const d = await regenerateAi(q.id)
    if (question.value?.id === q.id) ai.value = d
    ElMessage.success('AI 解析已重新生成')
  } finally {
    regenerating.value = false
  }
}

const R = (r: unknown) => r as api.Feedback
/** 提交人是「昵称（脱敏手机号）」，拆成两行显示 */
function who(user?: string) {
  const m = user?.match(/^(.*)（([^（）]*)）$/)
  if (!m) return { name: user || '-', phone: '' }
  return m[1] ? { name: m[1], phone: m[2] } : { name: m[2] || '-', phone: '' }
}
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <el-radio-group v-model="query.status" @change="search">
        <el-radio-button :value="0">待处理</el-radio-button>
        <el-radio-button :value="1">已处理</el-radio-button>
        <el-radio-button :value="undefined">全部</el-radio-button>
      </el-radio-group>
      <el-select v-model="query.type" placeholder="全部类型" clearable style="width: 130px" @change="search">
        <el-option label="题目纠错" :value="1" />
        <el-option label="意见建议" :value="2" />
      </el-select>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行处理 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="fb-table"
      row-class-name="clickable"
      @row-click="(r: unknown) => openHandle(R(r))"
    >
      <el-table-column label="内容">
        <template #default="{ row: r }">
          <div class="fb">
            <div class="text">
              <el-tag :type="R(r).type === 1 ? 'danger' : 'info'" size="small" class="type">
                {{ R(r).type === 1 ? '题目纠错' : '意见建议' }}
              </el-tag>
              {{ R(r).content }}
            </div>
            <div v-if="R(r).stemText" class="stem clamp1">题目 #{{ R(r).questionId }}：{{ R(r).stemText }}</div>
            <div v-if="R(r).reply" class="reply clamp1">回复：{{ R(r).reply }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="提交人">
        <template #default="{ row: r }">
          <div class="who" :title="R(r).user ?? ''">
            <div class="name">{{ who(R(r).user).name }}</div>
            <div v-if="who(R(r).user).phone" class="sub nowrap">{{ who(R(r).user).phone }}</div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="提交时间">
        <template #default="{ row: r }">
          <div class="nowrap" :title="R(r).createdAt">{{ R(r).createdAt.slice(0, 10) }}</div>
          <div class="sub nowrap">{{ R(r).createdAt.slice(11, 16) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态">
        <template #default="{ row: r }">
          <el-tag :type="R(r).status === 1 ? 'success' : 'warning'" size="small">
            {{ R(r).status === 1 ? '已处理' : '待处理' }}
          </el-tag>
          <div class="sub nowrap">#{{ R(r).id }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="96" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button v-if="R(r).questionId && R(r).stemText !== DELETED" link type="primary" @click.stop="editQuestion(R(r).questionId!)">改题</el-button>
            <el-button link type="primary" @click.stop="openHandle(R(r))">处理</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      :page-size="query.pageSize"
      :total="total"
      layout="total, prev, pager, next"
      style="margin-top: 16px; justify-content: flex-end"
      @current-change="load"
    />

    <el-dialog
      v-model="dialogVisible"
      :title="current ? `处理反馈 #${current.id}` : '处理反馈'"
      :width="current?.questionId ? '1080px' : '560px'"
      top="5vh"
    >
      <div v-if="current" :class="{ 'handle-grid': current.questionId }">
        <!-- 纠错：左边看完整题目 -->
        <div v-if="current.questionId" v-loading="questionLoading" class="question-col">
          <template v-if="question">
            <div class="q-head">
              <div class="q-tags">
                <el-tag size="small" effect="plain">{{ questionTypeLabel[question.type] ?? '题目' }}</el-tag>
                <el-tag v-if="question.section" size="small" effect="plain" type="info">{{ question.section }}</el-tag>
                <el-tag v-if="question.status !== 1" size="small" type="info">已下架</el-tag>
                <span class="sub">#{{ question.id }}</span>
              </div>
              <el-button type="primary" plain size="small" icon="Edit" @click="editQuestion(question.id)">改题</el-button>
            </div>
            <div v-if="questionPath" class="sub q-path">{{ questionPath }}</div>
            <!-- 题干、解析是保存时经过白名单过滤的富文本 -->
            <div class="rich" v-html="question.stem" />
            <div v-for="o in question.options" :key="o.key" class="option" :class="{ right: isRight(o.key) }">
              <b>{{ o.key }}.</b>
              <span class="option-text">{{ o.content }}</span>
              <el-icon v-if="isRight(o.key)" class="right-mark"><Check /></el-icon>
            </div>
            <div v-if="answerText" class="answer">标准答案：<b>{{ answerText }}</b></div>

            <div class="block-title">{{ isSubjective ? '参考答案' : '解析' }}</div>
            <div v-if="question.analysis" class="rich block" v-html="question.analysis" />
            <div v-else class="sub">没有填{{ isSubjective ? '参考答案' : '解析' }}</div>

            <template v-if="ai">
              <div class="block-title">
                AI 解析
                <el-tag v-if="ai.doubt === 1" type="warning" size="small">AI 认为标准答案可能有误</el-tag>
                <el-button link type="primary" size="small" class="regen" :loading="regenerating" @click="regenerate">重新生成</el-button>
              </div>
              <div v-loading="regenerating" element-loading-text="AI 正在生成，一般 10~30 秒…" class="block ai-text">{{ ai.content }}</div>
            </template>
          </template>
          <el-empty v-else-if="questionMissing" description="这道题已经被删除" :image-size="80" />
        </div>

        <!-- 右边：用户说的错误原因 + 回复 -->
        <div class="handle-col">
          <div class="report" :class="{ correction: current.type === 1 }">
            <div class="report-head">
              <el-tag :type="current.type === 1 ? 'danger' : 'info'" size="small">
                {{ current.type === 1 ? '题目纠错' : '意见建议' }}
              </el-tag>
              <span class="sub">
                {{ who(current.user).name }}<template v-if="who(current.user).phone"> · {{ who(current.user).phone }}</template>
                · {{ current.createdAt }}
              </span>
            </div>
            <div class="report-content">{{ current.content }}</div>
          </div>
          <el-form label-position="top">
            <el-form-item label="回复">
              <el-input
                v-model="form.reply"
                type="textarea"
                :autosize="{ minRows: 4, maxRows: 10 }"
                maxlength="500"
                show-word-limit
                placeholder="选填，用户在“我的反馈”里可以看到"
              />
              <div v-if="current.type === 1" class="quick">
                <span class="sub">快捷回复：</span>
                <el-button v-for="t in QUICK_REPLIES" :key="t" size="small" round @click="form.reply = t">{{ t }}</el-button>
              </div>
            </el-form-item>
            <el-form-item label="状态">
              <el-radio-group v-model="form.status">
                <el-radio :value="1">已处理</el-radio>
                <el-radio :value="0">待处理</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-form>
        </div>
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <QuestionEditDialog ref="editDialog" @saved="onQuestionSaved" />
  </div>
</template>

<style scoped>
.stem {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-bottom: 4px;
}
.reply {
  margin-top: 6px;
  color: var(--el-color-success);
  font-size: 13px;
}
.fb .stem {
  margin: 2px 0 0;
}
.fb .reply {
  margin-top: 2px;
  font-size: 12px;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.nowrap {
  white-space: nowrap;
}
.fb {
  min-width: 160px;
}
.text {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
  line-height: 1.6;
  color: var(--admin-ink);
}
.type {
  margin-right: 4px;
  vertical-align: 1px;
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
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
  color: var(--admin-ink);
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
.fb-table :deep(.clickable) {
  cursor: pointer;
}
.fb-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
.handle-grid {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 24px;
  min-height: 320px;
}
.question-col {
  max-height: 70vh;
  overflow-y: auto;
  padding-right: 8px;
  min-width: 0;
}
.handle-col {
  min-width: 0;
}
.q-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.q-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.q-path {
  margin: 6px 0 10px;
}
.rich {
  line-height: 1.7;
  word-break: break-word;
  color: var(--admin-ink);
}
.rich :deep(img) {
  max-width: 100%;
}
.rich :deep(p) {
  margin: 0 0 4px;
}
.option {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 6px;
  padding: 6px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  line-height: 1.6;
}
.option-text {
  flex: 1;
  min-width: 0;
  word-break: break-word;
}
.option.right {
  background: var(--el-color-success-light-9);
  color: var(--el-color-success-dark-2);
}
.right-mark {
  margin-top: 4px;
}
.answer {
  margin: 12px 0 4px;
}
.block-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 16px 0 6px;
  font-weight: 600;
  color: var(--admin-ink);
}
.block-title .regen {
  margin-left: auto;
}
.block {
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.ai-text {
  white-space: pre-wrap;
  line-height: 1.7;
  word-break: break-word;
  min-height: 40px;
}
.report {
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
  padding: 12px;
  margin-bottom: 16px;
}
.report.correction {
  background: var(--el-color-danger-light-9);
}
.report-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
}
.report-content {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.7;
  font-size: 15px;
  color: var(--admin-ink);
}
.quick {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}
.quick .el-button + .el-button {
  margin-left: 0;
}
</style>
