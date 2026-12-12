<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import { listModules, pageBanks } from '@/api/content'
import { questionTypeLabel, type ExamModule, type QuestionBank } from '@/types/content'

/**
 * 题目笔记：用户在做题时记的私密笔记（每人每题一条，文字 + 最多 6 张图片），用户端只有本人看得到。
 * 这里只看和删除，不能修改。
 */
const route = useRoute()
const router = useRouter()

type Field = 'keyword' | 'user' | 'questionId'
const FIELDS: { value: Field; label: string; placeholder: string }[] = [
  { value: 'keyword', label: '笔记内容', placeholder: '请输入笔记里的关键词' },
  { value: 'user', label: '用户', placeholder: '用户 ID / 手机号 / 用户名 / 昵称' },
  { value: 'questionId', label: '题目 ID', placeholder: '请输入题目 ID' },
]
const field = ref<Field>('keyword')
const kw = ref('')
const placeholder = computed(() => FIELDS.find((f) => f.value === field.value)!.placeholder)

const query = reactive({
  pageNum: 1,
  pageSize: 20,
  moduleId: undefined as number | undefined,
  bankId: undefined as number | undefined,
  userId: undefined as number | undefined,
  hasImage: false,
  sort: 'created',
})
const list = ref<api.NoteRow[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<api.NoteRow[]>([])

async function load() {
  const text = kw.value.trim()
  if (field.value === 'questionId' && text && !/^\d+$/.test(text)) {
    ElMessage.warning('题目 ID 只能是数字')
    return
  }
  loading.value = true
  try {
    const res = await api.pageNotes({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      moduleId: query.moduleId,
      bankId: query.bankId,
      userId: query.userId,
      hasImage: query.hasImage ? 1 : undefined,
      sort: query.sort,
      [field.value]: text ? (field.value === 'questionId' ? Number(text) : text) : undefined,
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

/** 从用户管理跳过来：只看这个用户 */
const userTag = ref('')
function clearUser() {
  query.userId = undefined
  userTag.value = ''
  router.replace({ query: {} })
  search()
}

onMounted(async () => {
  const uid = Number(route.query.userId)
  if (uid) {
    query.userId = uid
    userTag.value = String(route.query.name || `ID ${uid}`)
  }
  load()
  modules.value = await listModules()
})

// ---- 查看 / 删除 ----
const current = ref<api.NoteRow | null>(null)

function userName(u: api.NoteRow['user']) {
  return u.nickname || u.username || `ID ${u.id}`
}

function toQuestion(row: api.NoteRow) {
  router.push({ name: 'questions', query: { questionId: row.questionId } })
}

async function remove(rows: api.NoteRow[]) {
  if (!rows.length) return
  const msg =
    rows.length === 1
      ? `删除「${userName(rows[0].user)}」在题目 #${rows[0].questionId} 的笔记？`
      : `删除选中的 ${rows.length} 条笔记？`
  await ElMessageBox.confirm(`${msg}用户自己也会看不到，删除后不能恢复。`, '删除笔记', {
    type: 'warning',
    confirmButtonText: '删除',
    confirmButtonClass: 'el-button--danger',
  })
  if (rows.length === 1) {
    await api.deleteNote(rows[0].id)
  } else {
    await api.batchDeleteNotes(rows.map((r) => r.id))
  }
  ElMessage.success('已删除')
  if (current.value && rows.some((r) => r.id === current.value!.id)) {
    current.value = null
  }
  // 当前页删空了往前翻一页
  if (rows.length >= list.value.length && query.pageNum > 1) {
    query.pageNum--
  }
  load()
}
</script>

<template>
  <div class="page-card">
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="用户做题时记的私密笔记（用户端只有本人看得到），每人每题一条。这里可以查看和删除，不能修改。"
      style="margin-bottom: 14px"
    />

    <div class="toolbar">
      <el-button type="danger" plain :disabled="!selected.length" @click="remove(selected)">
        删除{{ selected.length ? `（${selected.length}）` : '' }}
      </el-button>
      <el-tag v-if="query.userId" closable size="large" @close="clearUser">只看用户：{{ userTag }}</el-tag>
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
      <el-select v-model="query.sort" style="width: 130px" @change="search">
        <el-option label="按添加时间" value="created" />
        <el-option label="按修改时间" value="updated" />
      </el-select>
      <el-checkbox v-model="query.hasImage" border @change="search">只看带图片</el-checkbox>
      <el-input v-model="kw" :placeholder="placeholder" clearable style="width: 340px" @keyup.enter="search" @clear="search">
        <template #prepend>
          <el-select v-model="field" style="width: 100px">
            <el-option v-for="f in FIELDS" :key="f.value" :label="f.label" :value="f.value" />
          </el-select>
        </template>
        <template #append>
          <el-button icon="Search" @click="search" />
        </template>
      </el-input>
    </div>

    <el-table v-loading="loading" :data="list" border row-key="id" @selection-change="(rows: api.NoteRow[]) => (selected = rows)">
      <el-table-column type="selection" width="44" />
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column label="笔记" min-width="300">
        <template #default="{ row }">
          <div class="note-text" @click="current = row as api.NoteRow">{{ (row as api.NoteRow).content || '（只有图片）' }}</div>
          <div v-if="(row as api.NoteRow).images.length" class="thumbs">
            <el-image
              v-for="(src, i) in (row as api.NoteRow).images"
              :key="src"
              :src="src"
              :preview-src-list="(row as api.NoteRow).images"
              :initial-index="i"
              preview-teleported
              fit="cover"
              class="thumb"
            />
          </div>
        </template>
      </el-table-column>
      <el-table-column label="用户" width="230">
        <template #default="{ row }">
          <div class="user">
            <el-avatar :size="40" :src="(row as api.NoteRow).user.avatar ?? undefined" icon="UserFilled" />
            <div class="user-info">
              <div>ID：{{ (row as api.NoteRow).user.id }}</div>
              <div>用户：{{ (row as api.NoteRow).user.username ?? '-' }}</div>
              <div>
                昵称：{{ (row as api.NoteRow).user.nickname ?? '-' }}
                <el-tag v-if="(row as api.NoteRow).user.status === 0" type="info" size="small">已禁用</el-tag>
                <el-tag v-else-if="(row as api.NoteRow).user.status == null" type="info" size="small">已注销</el-tag>
              </div>
              <div v-if="(row as api.NoteRow).user.phone" class="sub">{{ (row as api.NoteRow).user.phone }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="来源" min-width="280">
        <template #default="{ row }">
          <div class="source">
            <div class="ellipsis">
              <el-icon><Collection /></el-icon>
              {{ (row as api.NoteRow).moduleName ? `${(row as api.NoteRow).moduleName} · ` : '' }}{{ (row as api.NoteRow).bankName ?? '-' }}
            </div>
            <div class="ellipsis">
              <el-icon><List /></el-icon>
              {{ (row as api.NoteRow).chapterName ?? '-' }}
            </div>
            <div class="ellipsis">
              <el-icon><Document /></el-icon>
              <template v-if="(row as api.NoteRow).questionExists">
                <el-tag v-if="(row as api.NoteRow).questionType" size="small" effect="plain">
                  {{ questionTypeLabel[(row as api.NoteRow).questionType!] }}
                </el-tag>
                #{{ (row as api.NoteRow).questionId }} {{ (row as api.NoteRow).stemText }}
              </template>
              <span v-else class="sub">#{{ (row as api.NoteRow).questionId }} 题目已被删除</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="215">
        <template #default="{ row }">
          <div class="nowrap">添加 {{ (row as api.NoteRow).createdAt }}</div>
          <div v-if="(row as api.NoteRow).updatedAt !== (row as api.NoteRow).createdAt" class="sub nowrap">
            修改 {{ (row as api.NoteRow).updatedAt }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="current = row as api.NoteRow">查看</el-button>
          <el-button v-if="(row as api.NoteRow).questionExists" link type="primary" @click="toQuestion(row as api.NoteRow)">看题</el-button>
          <el-button link type="danger" @click="remove([row as api.NoteRow])">删除</el-button>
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

    <el-dialog :model-value="!!current" title="笔记详情" width="640px" @close="current = null">
      <template v-if="current">
        <el-descriptions :column="1" border size="small" label-width="64px">
          <el-descriptions-item label="用户">
            {{ userName(current.user) }}（ID {{ current.user.id }}{{ current.user.username ? ` · ${current.user.username}` : ''
            }}{{ current.user.phone ? ` · ${current.user.phone}` : '' }}）
          </el-descriptions-item>
          <el-descriptions-item label="来源">
            {{ [current.moduleName, current.bankName, current.chapterName].filter(Boolean).join(' / ') }}
          </el-descriptions-item>
          <el-descriptions-item label="题目">
            <template v-if="current.questionExists">
              <el-tag v-if="current.questionType" size="small" effect="plain">{{ questionTypeLabel[current.questionType] }}</el-tag>
              #{{ current.questionId }} {{ current.stemText }}
            </template>
            <span v-else>#{{ current.questionId }} 题目已被删除</span>
          </el-descriptions-item>
          <el-descriptions-item label="时间">
            添加 {{ current.createdAt }}<template v-if="current.updatedAt !== current.createdAt">，修改 {{ current.updatedAt }}</template>
          </el-descriptions-item>
        </el-descriptions>
        <div class="detail-text">{{ current.content || '（没有文字）' }}</div>
        <div v-if="current.images.length" class="detail-images">
          <el-image
            v-for="(src, i) in current.images"
            :key="src"
            :src="src"
            :preview-src-list="current.images"
            :initial-index="i"
            preview-teleported
            fit="cover"
            class="detail-image"
          />
        </div>
      </template>
      <template #footer>
        <el-button v-if="current?.questionExists" @click="toQuestion(current!)">看题</el-button>
        <el-button type="danger" plain @click="remove([current!])">删除</el-button>
        <el-button type="primary" @click="current = null">关闭</el-button>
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
.note-text {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  white-space: pre-wrap;
  line-height: 1.6;
  cursor: pointer;
}
.thumbs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.thumb {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color-lighter);
}
.user {
  display: flex;
  align-items: center;
  gap: 10px;
}
.user-info {
  min-width: 0;
  line-height: 1.6;
}
.source {
  line-height: 1.8;
}
.source .el-icon {
  vertical-align: -2px;
  color: var(--el-color-primary);
}
.ellipsis {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.detail-text {
  margin-top: 16px;
  padding: 12px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  white-space: pre-wrap;
  line-height: 1.7;
  max-height: 360px;
  overflow-y: auto;
}
.detail-images {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}
.detail-image {
  width: 120px;
  height: 120px;
  border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
}
</style>
