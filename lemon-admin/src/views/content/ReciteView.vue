<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type UploadFile } from 'element-plus'
import * as api from '@/api/recite'
import { useContentTree } from '@/composables/useContentTree'
import { listModules } from '@/api/content'
import type { ExamModule } from '@/types/content'

const { tree } = useContentTree()
const banks = computed(() => tree.value)

// ==================== 列表 ====================

const list = ref<api.ReciteBook[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    list.value = await api.listReciteBooks()
  } finally {
    loading.value = false
  }
}
const modules = ref<ExamModule[]>([])
onMounted(() => {
  load()
  listModules().then((m) => (modules.value = m))
})
const moduleName = (id: number | null) => (id == null ? '不限' : (modules.value.find((m) => m.id === id)?.name ?? `#${id}`))
const R = (r: unknown) => r as api.ReciteBook

async function toggleStatus(row: api.ReciteBook, val: string | number | boolean) {
  const status = val ? 1 : 0
  await api.updateReciteBook(row.id, { status })
  row.status = status
  ElMessage.success(status ? '已上架' : '已下架')
}

async function remove(row: api.ReciteBook) {
  await ElMessageBox.confirm(
    `确定删除背诵资料「${row.name}」吗？删除后用户端立即看不到，题库里的题目不受影响。`,
    '提示',
    { type: 'warning' },
  )
  await api.deleteReciteBook(row.id)
  ElMessage.success('已删除')
  load()
}

// ==================== 编辑名称 / 简介 / 排序 ====================

const editVisible = ref(false)
const editing = reactive({ id: 0, name: '', intro: '', sort: 0, moduleId: 0 })
const editSaving = ref(false)

function openEdit(row: api.ReciteBook) {
  Object.assign(editing, { id: row.id, name: row.name, intro: row.intro ?? '', sort: row.sort, moduleId: row.moduleId ?? 0 })
  editVisible.value = true
}

async function saveEdit() {
  if (!editing.name.trim()) {
    ElMessage.warning('请填写名称')
    return
  }
  editSaving.value = true
  try {
    await api.updateReciteBook(editing.id, { name: editing.name.trim(), intro: editing.intro.trim(), sort: editing.sort, moduleId: editing.moduleId })
    ElMessage.success('已保存')
    editVisible.value = false
    load()
  } finally {
    editSaving.value = false
  }
}

/** 点一行编辑；点上架开关那一格不算 */
function onRowClick(r: unknown, column: { columnKey?: string } | null) {
  if (column?.columnKey === 'status') return
  openEdit(R(r))
}

// ==================== 导入 ====================

const importVisible = ref(false)
const importTarget = ref<api.ReciteBook | null>(null)
const importFile = ref<File | null>(null)
const linkBankId = ref<number>()
const importing = ref(false)
const result = ref<api.ReciteImportResult | null>(null)

function openImport(row?: api.ReciteBook) {
  importTarget.value = row ?? null
  importFile.value = null
  linkBankId.value = row?.linkBankId ?? undefined
  result.value = null
  importVisible.value = true
}

function onFile(f: UploadFile) {
  importFile.value = f.raw ?? null
}

async function doImport() {
  if (!importFile.value) {
    ElMessage.warning('请选择背诵资料 JSON 文件')
    return
  }
  importing.value = true
  try {
    result.value = await api.importReciteBook(importFile.value, importTarget.value?.id, linkBankId.value)
    ElMessage.success(`导入成功，共 ${result.value.itemCount} 题`)
    load()
  } finally {
    importing.value = false
  }
}
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <span class="muted">
        背诵模块免费开放，用户端底部“背诵”tab 里按资料展示。资料独立存储，不会修改题库里的题目。
      </span>
      <span class="spacer" />
      <el-button type="primary" icon="Upload" @click="openImport()">导入新资料</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行编辑 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="recite-table"
      row-class-name="clickable"
      @row-click="onRowClick"
    >
      <el-table-column label="资料">
        <template #default="{ row: r }">
          <div class="name">{{ R(r).name }}</div>
          <div v-if="R(r).intro" class="intro sub" :title="R(r).intro!">{{ R(r).intro }}</div>
          <div class="meta sub">
            <span class="nowrap">模块 {{ moduleName(R(r).moduleId) }}</span>
            <span class="nowrap">#{{ R(r).id }}</span>
            <span class="nowrap">排序 {{ R(r).sort }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="套数 / 题数">
        <template #default="{ row: r }">
          <div class="nowrap">{{ R(r).sets.length }} 套</div>
          <div class="sub nowrap">{{ R(r).itemCount }} 题</div>
        </template>
      </el-table-column>
      <el-table-column label="对照题库">
        <template #default="{ row: r }">
          <template v-if="R(r).linkBankId">
            <div class="link">{{ R(r).linkBankName ?? `题库 ${R(r).linkBankId}（已删除）` }}</div>
            <div class="sub">对照上 {{ R(r).linkedCount }} / {{ R(r).itemCount }} 题</div>
          </template>
          <span v-else class="sub nowrap">未对照</span>
        </template>
      </el-table-column>
      <el-table-column label="上架" column-key="status" align="center">
        <template #default="{ row: r }">
          <el-switch :model-value="R(r).status === 1" @change="(v: string | number | boolean) => toggleStatus(R(r), v)" />
        </template>
      </el-table-column>
      <el-table-column label="更新时间">
        <template #default="{ row: r }">
          <template v-if="R(r).updatedAt">
            <div class="nowrap" :title="R(r).updatedAt!">{{ R(r).updatedAt!.slice(0, 10) }}</div>
            <div class="sub nowrap">{{ R(r).updatedAt!.slice(11, 16) }}</div>
          </template>
          <span v-else class="sub">-</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="164" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click.stop="openEdit(R(r))">编辑</el-button>
            <el-button link type="primary" @click.stop="openImport(R(r))">重新导入</el-button>
            <el-button link class="muted-danger" @click.stop="remove(R(r))">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <!-- 编辑 -->
    <el-dialog v-model="editVisible" title="编辑背诵资料" width="480px">
      <el-form label-width="70px">
        <el-form-item label="名称" required>
          <el-input v-model="editing.name" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="editing.intro" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
        <el-form-item label="所属模块">
          <el-select v-model="editing.moduleId" style="width: 200px">
            <el-option label="不限（所有端都显示）" :value="0" />
            <el-option v-for="m in modules" :key="m.id" :label="m.name" :value="m.id" />
          </el-select>
          <div class="muted small">只在显示这个模块的小程序 / 网页端里出现（「系统 → 小程序管理」里设置各端显示哪些模块）</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="editing.sort" :min="0" :max="9999" />
          <span class="muted small" style="margin-left: 8px">越小越靠前</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSaving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 导入 -->
    <el-dialog
      v-model="importVisible"
      :title="importTarget ? `重新导入「${importTarget.name}」` : '导入新背诵资料'"
      width="560px"
    >
      <el-form label-width="80px">
        <el-form-item label="资料文件" required>
          <el-upload :auto-upload="false" :limit="1" accept=".json" :on-change="onFile" :on-remove="() => (importFile = null)">
            <el-button icon="Document">选择 JSON 文件</el-button>
            <template #tip>
              <div class="muted small">
                由背诵网站的 export_lemon.py 生成。
                <template v-if="importTarget">重新导入会替换这份资料的全部条目，用户的“已掌握”标记按套号和题号保留。</template>
              </div>
            </template>
          </el-upload>
        </el-form-item>
        <el-form-item label="对照题库">
          <el-select v-model="linkBankId" placeholder="不对照" clearable filterable style="width: 100%">
            <el-option v-for="b in banks" :key="b.id" :label="b.label" :value="b.id" />
          </el-select>
          <div class="muted small">
            可选。按题干只读对照题库里的题目，对照上后用户端可以“去刷这套”。不会修改题库。
          </div>
        </el-form-item>
      </el-form>

      <el-alert v-if="result" :closable="false" type="success" show-icon style="margin-top: 8px">
        <template #title>
          导入 {{ result.itemCount }} 题<template v-if="linkBankId">，对照上题库 {{ result.linkedCount }} 题</template>
        </template>
        <div v-if="linkBankId && result.unlinked.length" class="small">
          没对照上的题（{{ result.unlinked.length }}）：{{ result.unlinked.slice(0, 30).join('、') }}
          <template v-if="result.unlinked.length > 30"> 等</template>
        </div>
      </el-alert>

      <template #footer>
        <el-button @click="importVisible = false">{{ result ? '关闭' : '取消' }}</el-button>
        <el-button v-if="!result" type="primary" :loading="importing" @click="doImport">导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.small {
  font-size: 12px;
  line-height: 1.5;
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* 名称、简介、题库名限制行数，允许换行计算，不会把列撑宽 */
.name,
.intro,
.link {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
  line-height: 1.5;
}
.name {
  min-width: 120px;
  -webkit-line-clamp: 2;
  font-weight: 500;
  color: var(--admin-ink);
}
.intro {
  -webkit-line-clamp: 1;
}
.link {
  min-width: 96px;
  -webkit-line-clamp: 2;
}
.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0 8px;
  margin-top: 2px;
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
.recite-table :deep(.clickable) {
  cursor: pointer;
}
.recite-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
