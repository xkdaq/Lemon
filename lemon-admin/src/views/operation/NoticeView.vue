<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import * as api from '@/api/operation'
import { appNames, parseAppIds, useMiniApps } from '@/api/miniApp'
import AppScopeSelect from '@/components/AppScopeSelect.vue'

const apps = useMiniApps()

const query = reactive({ pageNum: 1, pageSize: 20 })
const list = ref<api.Notice[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await api.pageNotices(query)
    list.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<api.NoticeSave & { appIds: number[] }>({ title: '', content: '', sort: 0, status: 1, appIds: [] })

function openDialog(row?: api.Notice) {
  editingId.value = row?.id ?? null
  Object.assign(form, { title: row?.title ?? '', content: row?.content ?? '', sort: row?.sort ?? 0, status: row?.status ?? 1, appIds: parseAppIds(row?.appIds) })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate()
  if (editingId.value) {
    await api.updateNotice(editingId.value, form)
  } else {
    await api.createNotice(form)
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  load()
}

async function toggle(row: api.Notice) {
  await api.updateNotice(row.id, { title: row.title, content: row.content, sort: row.sort, status: row.status === 1 ? 0 : 1 })
  load()
}

async function remove(row: api.Notice) {
  await ElMessageBox.confirm(`确定删除公告「${row.title}」吗？`, '提示', { type: 'warning' })
  await api.deleteNotice(row.id)
  ElMessage.success('已删除')
  load()
}

const R = (r: unknown) => r as api.Notice
const day = (t: string) => t.slice(0, 10)
const hm = (t: string) => t.slice(11, 16)
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <span class="muted">上架的公告按排序显示在用户端首页（最多 5 条，首页展示第一条）。</span>
      <span class="spacer" />
      <el-button type="primary" icon="Plus" @click="openDialog()">新建公告</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行编辑 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="notice-table"
      row-class-name="clickable"
      @row-click="(r: unknown) => openDialog(R(r))"
    >
      <el-table-column label="标题">
        <template #default="{ row: r }">
          <div class="title-cell">
            <div class="title clamp2">{{ R(r).title }}</div>
            <div class="meta">
              <el-tag :type="R(r).status === 1 ? 'success' : 'info'" size="small">{{ R(r).status === 1 ? '上架' : '下架' }}</el-tag>
              <span class="sub nowrap">#{{ R(r).id }} · 排序 {{ R(r).sort }}</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="内容">
        <template #default="{ row: r }">
          <div class="content clamp2" :title="R(r).content ?? ''">{{ R(r).content || '-' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="显示在">
        <template #default="{ row: r }">
          <div class="scope clamp2">{{ appNames(parseAppIds(R(r).appIds), apps) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="创建时间">
        <template #default="{ row: r }">
          <div class="nowrap" :title="R(r).createdAt">{{ day(R(r).createdAt) }}</div>
          <div class="sub nowrap">{{ hm(R(r).createdAt) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="124" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click.stop="openDialog(R(r))">编辑</el-button>
            <el-button link type="primary" @click.stop="toggle(R(r))">{{ R(r).status === 1 ? '下架' : '上架' }}</el-button>
            <el-button link class="muted-danger" @click.stop="remove(R(r))">删除</el-button>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑公告' : '新建公告'" width="520px">
      <el-form ref="formRef" :model="form" label-width="70px">
        <el-form-item label="标题" prop="title" :rules="{ required: true, message: '请输入标题' }">
          <el-input v-model="form.title" maxlength="128" show-word-limit />
        </el-form-item>
        <el-form-item label="内容">
          <el-input v-model="form.content" type="textarea" :rows="5" maxlength="5000" />
        </el-form-item>
        <el-form-item label="显示在">
          <AppScopeSelect v-model="form.appIds" :apps="apps" />
          <div class="hint">不选 = 所有小程序和网页端都显示</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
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
.hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.muted {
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
/* 最多两行，多余省略；允许换行计算，所以不会把列撑宽 */
.clamp2 {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.title-cell {
  min-width: 140px;
}
.title {
  font-weight: 500;
  color: var(--admin-ink);
  line-height: 1.5;
}
.meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
}
.content {
  min-width: 140px;
  line-height: 1.6;
}
.scope {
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
.notice-table :deep(.clickable) {
  cursor: pointer;
}
.notice-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
