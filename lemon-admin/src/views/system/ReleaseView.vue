<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import * as api from '@/api/release'
import { KIND_TEXT, ST, STATUS } from '@/api/release'

const summary = ref<api.TargetSummary[]>([])
const targets = computed(() => summary.value.map((s) => s.target))

const query = reactive<{ pageNum: number; pageSize: number; key?: string; status?: number }>({ pageNum: 1, pageSize: 20 })
const list = ref<api.Release[]>([])
const total = ref(0)
const loading = ref(false)

async function loadSummary() {
  summary.value = await api.getReleaseSummary()
}
async function loadList() {
  loading.value = true
  try {
    const res = await api.pageReleases(query)
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}
function reload() {
  loadSummary()
  loadList()
}
onMounted(reload)

function search() {
  query.pageNum = 1
  loadList()
}
/** 点上面的卡片：只看这个端的记录，再点一次取消 */
function filterBy(key: string) {
  query.key = query.key === key ? undefined : key
  search()
}

// ==================== 时间显示 ====================

const toDate = (s: string) => new Date(s.replace(' ', 'T'))
/** 今天 / 昨天 / 前天 / N 天前 / 日期，再带上时分 */
function relTime(s: string | null) {
  if (!s) return ''
  const d = toDate(s)
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  const day = new Date(d)
  day.setHours(0, 0, 0, 0)
  const n = Math.round((today.getTime() - day.getTime()) / 86400000)
  const hm = s.slice(11, 16)
  if (n === 0) return `今天 ${hm}`
  if (n === 1) return `昨天 ${hm}`
  if (n === 2) return `前天 ${hm}`
  if (n > 0 && n < 30) return `${n} 天前`
  return d.getFullYear() === new Date().getFullYear() ? s.slice(5, 16) : s.slice(0, 10)
}
/** 从 from 到 to（默认现在）过了多久 */
function span(from: string | null, to?: string | null) {
  if (!from) return ''
  const ms = (to ? toDate(to) : new Date()).getTime() - toDate(from).getTime()
  const h = Math.floor(ms / 3600000)
  if (h < 1) return '不到 1 小时'
  if (h < 48) return `${h} 小时`
  return `${Math.floor(h / 24)} 天`
}
const short = (c: string | null) => (c && /^[0-9a-f]{8,40}$/i.test(c) ? c.slice(0, 7) : (c ?? ''))
const md = (s: string | null) => (s ? s.slice(5, 16) : '')

function pendingText(p: api.Release) {
  if (p.status === ST.REVIEWING) return `提审 ${span(p.submittedAt)}`
  return `${relTime(p.reviewedAt)} 通过，待发布`
}

// ==================== 登记 / 编辑 ====================

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  key: '',
  version: '',
  commitHash: '',
  content: '',
  status: ST.REVIEWING as number,
  submittedAt: null as string | null,
  reviewedAt: null as string | null,
  releasedAt: null as string | null,
  remark: '',
})
const formTarget = computed(() => targets.value.find((t) => t.key === form.key))
const needsReview = computed(() => formTarget.value?.needsReview ?? false)
const lastVersion = computed(() => summary.value.find((s) => s.target.key === form.key)?.lastVersion)
const statusOptions = computed(() =>
  (needsReview.value ? [ST.REVIEWING, ST.APPROVED, ST.RELEASED, ST.REJECTED, ST.WITHDRAWN, ST.ROLLED_BACK] : [ST.RELEASED, ST.ROLLED_BACK]).map(
    (v) => ({ value: v, label: STATUS[v].text }),
  ),
)
const showSubmitted = computed(() => needsReview.value)
const showReviewed = computed(() => needsReview.value && ([ST.APPROVED, ST.RELEASED, ST.REJECTED] as number[]).includes(form.status))
const showReleased = computed(() => ([ST.RELEASED, ST.ROLLED_BACK] as number[]).includes(form.status))

/** 换端：没有审核的端只能是已发布 / 已回退 */
function onTargetChange() {
  if (!needsReview.value && form.status !== ST.RELEASED && form.status !== ST.ROLLED_BACK) form.status = ST.RELEASED
}

function openDialog(row?: api.Release, key?: string) {
  editingId.value = row?.id ?? null
  const k = row?.key ?? key ?? query.key ?? targets.value[0]?.key ?? ''
  const review = targets.value.find((t) => t.key === k)?.needsReview ?? false
  Object.assign(form, {
    key: k,
    version: row?.version ?? '',
    commitHash: row?.commitHash ?? '',
    content: row?.content ?? '',
    status: row?.status ?? (review ? ST.REVIEWING : ST.RELEASED),
    submittedAt: row?.submittedAt ?? null,
    reviewedAt: row?.reviewedAt ?? null,
    releasedAt: row?.releasedAt ?? null,
    remark: row?.remark ?? '',
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

async function save() {
  await formRef.value?.validate()
  const t = formTarget.value
  if (!t) return ElMessage.warning('请选择端')
  const data: api.ReleaseSave = {
    target: t.target,
    appId: t.appId,
    version: form.version,
    commitHash: form.commitHash,
    content: form.content,
    status: form.status,
    // 不显示的时间不提交：比如改回审核中，原来的发布时间就清掉
    submittedAt: showSubmitted.value ? form.submittedAt : null,
    reviewedAt: showReviewed.value ? form.reviewedAt : null,
    releasedAt: showReleased.value ? form.releasedAt : null,
    remark: form.remark,
  }
  if (editingId.value) {
    await api.updateRelease(editingId.value, data)
  } else {
    await api.createRelease(data)
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  reload()
}

// ==================== 快捷操作 ====================

async function setStatus(row: api.Release, status: number, remark?: string) {
  await api.changeReleaseStatus(row.id, status, remark)
  ElMessage.success(`已标记为「${STATUS[status].text}」`)
  reload()
}
async function reject(row: api.Release) {
  const { value } = await ElMessageBox.prompt('未通过的原因（可不填，记在备注里）', `${row.targetName} ${row.version} 审核未通过`, {
    inputType: 'textarea',
    inputValue: row.remark ?? '',
    confirmButtonText: '标记未通过',
  })
  setStatus(row, ST.REJECTED, value ?? '')
}
async function withdraw(row: api.Release) {
  await ElMessageBox.confirm(`确定把「${row.targetName}」${row.version} 标记为已撤回吗？`, '提示', { type: 'warning' })
  setStatus(row, ST.WITHDRAWN)
}
async function release(row: api.Release) {
  await ElMessageBox.confirm(`确定「${row.targetName}」${row.version} 已经发布到线上了吗？发布时间记为现在，之后可以在编辑里改。`, '标记已发布', {
    confirmButtonText: '已发布',
  })
  setStatus(row, ST.RELEASED)
}
async function rollback(row: api.Release) {
  const { value } = await ElMessageBox.prompt(
    `「${row.targetName}」${row.version} 标记为已回退后，线上版本变回上一条已发布的记录。回退原因（可不填）：`,
    '版本回退',
    { inputType: 'textarea', confirmButtonText: '标记回退', type: 'warning' },
  )
  setStatus(row, ST.ROLLED_BACK, value || undefined)
}
async function remove(row: api.Release) {
  await ElMessageBox.confirm(`确定删除「${row.targetName}」${row.version} 这条记录吗？`, '提示', { type: 'warning' })
  await api.deleteRelease(row.id)
  ElMessage.success('已删除')
  reload()
}
</script>

<template>
  <div>
    <div class="page-card">
      <div class="toolbar">
        <h4 class="section-title">当前线上</h4>
        <span class="muted">每个端「已发布」里发布时间最新的一条；标记回退后自动变回上一条。点卡片只看这个端的记录。</span>
      </div>
      <div class="targets" :style="{ gridTemplateColumns: `repeat(${summary.length || 1}, minmax(0, 1fr))` }">
        <div
          v-for="s in summary"
          :key="s.target.key"
          class="target"
          :class="{ active: query.key === s.target.key }"
          :title="`${s.target.name}（${KIND_TEXT[s.target.kind]}）`"
          @click="filterBy(s.target.key)"
        >
          <div class="t-head">
            <span class="t-name">{{ s.target.name }}</span>
          </div>
          <template v-if="s.online">
            <div class="t-ver">
              <span class="mono">{{ s.online.version }}</span>
              <span v-if="s.online.commitHash" class="t-commit mono">{{ short(s.online.commitHash) }}</span>
            </div>
            <div class="t-time" :title="s.online.releasedAt ?? ''">{{ relTime(s.online.releasedAt) }} 发布</div>
          </template>
          <div v-else class="t-empty">还没有登记</div>
          <div v-for="p in s.pending" :key="p.id" class="t-pending">
            <el-tag size="small" :type="STATUS[p.status].type">{{ STATUS[p.status].text }}</el-tag>
            <span class="mono">{{ p.version }}</span>
            <span class="muted">{{ pendingText(p) }}</span>
          </div>
          <el-button class="t-add" link type="primary" icon="Plus" title="登记" @click.stop="openDialog(undefined, s.target.key)" />
        </div>
      </div>
    </div>

    <div class="page-card" style="margin-top: 16px">
      <div class="toolbar">
        <el-select v-model="query.key" placeholder="全部端" clearable style="width: 180px" @change="search">
          <el-option v-for="t in targets" :key="t.key" :label="t.name" :value="t.key" />
        </el-select>
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 130px" @change="search">
          <el-option v-for="(v, k) in STATUS" :key="k" :label="v.text" :value="Number(k)" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" icon="Plus" @click="openDialog()">登记发布</el-button>
      </div>

      <el-table v-loading="loading" :data="list" border>
        <el-table-column label="端 / 版本" min-width="140">
          <template #default="{ row }">
            <div class="r-target">{{ (row as api.Release).targetName }}</div>
            <div class="r-ver">
              <span class="mono">{{ row.version }}</span>
              <span v-if="row.commitHash" class="sub mono">{{ short(row.commitHash) }}</span>
              <el-tag v-if="row.online" size="small" type="success" effect="dark">线上</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="84">
          <template #default="{ row }">
            <el-tag size="small" :type="STATUS[(row as api.Release).status]?.type">{{ STATUS[(row as api.Release).status]?.text }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新内容 / 备注" min-width="150">
          <template #default="{ row }">
            <div class="clip" :title="row.content ?? ''">{{ row.content || '—' }}</div>
            <div v-if="row.remark" class="clip sub" :title="row.remark">备注：{{ row.remark }}</div>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="160">
          <template #default="{ row }">
            <div v-if="row.submittedAt" class="time-line"><span class="sub">提审</span> {{ md(row.submittedAt) }}</div>
            <div v-if="row.reviewedAt" class="time-line">
              <span class="sub">审核</span> {{ md(row.reviewedAt) }}
              <span v-if="row.submittedAt" class="sub">（{{ span(row.submittedAt, row.reviewedAt) }}）</span>
            </div>
            <div v-if="row.releasedAt" class="time-line"><span class="sub">发布</span> {{ md(row.releasedAt) }}</div>
            <div v-if="row.adminName" class="sub">{{ row.adminName }} 登记</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <div class="r-ops">
              <template v-if="row.status === ST.REVIEWING">
                <el-button link type="primary" @click="setStatus(row as api.Release, ST.APPROVED)">通过</el-button>
                <el-button link type="danger" @click="reject(row as api.Release)">未通过</el-button>
              </template>
              <el-button v-if="row.status === ST.APPROVED || row.status === ST.REVIEWING" link type="success" @click="release(row as api.Release)">
                发布
              </el-button>
              <el-button v-if="row.status === ST.APPROVED" link @click="withdraw(row as api.Release)">撤回</el-button>
              <el-button v-if="row.online" link type="warning" @click="rollback(row as api.Release)">回退</el-button>
              <el-button link type="primary" @click="openDialog(row as api.Release)">编辑</el-button>
              <el-button link type="danger" @click="remove(row as api.Release)">删除</el-button>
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
        @current-change="loadList"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑发布记录' : '登记发布'" width="560px">
      <el-form ref="formRef" :model="form" label-width="80px">
        <el-form-item label="端" prop="key" :rules="{ required: true, message: '请选择端' }">
          <el-select v-model="form.key" style="width: 100%" @change="onTargetChange">
            <el-option v-for="t in targets" :key="t.key" :label="`${t.name}（${KIND_TEXT[t.kind]}）`" :value="t.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="版本号" prop="version" :rules="{ required: true, message: '请填写版本号' }">
          <el-input v-model="form.version" maxlength="32" :placeholder="lastVersion ? `上次登记的是 ${lastVersion}` : '如 1.2.0'" />
        </el-form-item>
        <el-form-item label="提交">
          <el-input v-model="form.commitHash" maxlength="40" placeholder="对应的 git 提交，如 bf6a72f（可不填）" />
        </el-form-item>
        <el-form-item label="更新内容">
          <el-input v-model="form.content" type="textarea" :rows="4" maxlength="1000" show-word-limit />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio v-for="o in statusOptions" :key="o.value" :value="o.value">{{ o.label }}</el-radio>
          </el-radio-group>
          <div v-if="!needsReview" class="hint">网页端、管理后台、后端没有审核，部署完登记一条「已发布」即可</div>
        </el-form-item>
        <el-form-item v-if="showSubmitted" label="提审时间">
          <el-date-picker v-model="form.submittedAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="留空 = 现在（审核中时）" />
        </el-form-item>
        <el-form-item v-if="showReviewed" label="审核时间">
          <el-date-picker v-model="form.reviewedAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="留空 = 现在" />
        </el-form-item>
        <el-form-item v-if="showReleased" label="发布时间">
          <el-date-picker v-model="form.releasedAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="留空 = 现在" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" placeholder="如未通过原因、回退原因" />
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
.section-title {
  margin: 0;
  font-size: 15px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.targets {
  display: grid;
  gap: 12px;
}
.target {
  position: relative;
  border: 1px solid var(--admin-border);
  border-radius: 10px;
  padding: 12px 14px;
  cursor: pointer;
  min-width: 0;
  transition: border-color 0.15s, background 0.15s;
}
.target:hover {
  background: var(--admin-hover);
}
.target.active {
  border-color: var(--admin-ink);
}
.t-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-right: 22px;
}
.t-name {
  font-weight: 600;
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.t-ver {
  margin-top: 8px;
  font-size: 20px;
  font-weight: 600;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  column-gap: 8px;
}
.t-commit {
  font-size: 12px;
  font-weight: 400;
  color: var(--admin-muted);
}
.t-time {
  margin-top: 2px;
  font-size: 13px;
  color: var(--admin-spark-text);
}
.t-empty {
  margin-top: 14px;
  font-size: 13px;
  color: var(--admin-muted);
}
.t-pending {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.t-add {
  position: absolute;
  top: 10px;
  right: 10px;
}
.r-target {
  font-weight: 600;
}
.r-ver {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.clip {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.r-ops {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 12px;
}
.r-ops .el-button {
  margin-left: 0;
}
.time-line {
  font-size: 12.5px;
  line-height: 1.6;
}
</style>
