<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox, type UploadFile } from 'element-plus'
import * as api from '@/api/operation'
import { uploadImage } from '@/api/file'
import { appNames, parseAppIds, useMiniApps } from '@/api/miniApp'
import AppScopeSelect from '@/components/AppScopeSelect.vue'

const apps = useMiniApps()

const list = ref<api.Banner[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    list.value = await api.listBanners()
  } finally {
    loading.value = false
  }
}
onMounted(load)

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const uploading = ref(false)
const editForm = ref<api.BannerSave & { appIds: number[] }>({ image: '', link: '', sort: 0, status: 1, appIds: [] })

function openDialog(row?: api.Banner) {
  editingId.value = row?.id ?? null
  editForm.value = { image: row?.image ?? '', link: row?.link ?? '', sort: row?.sort ?? 0, status: row?.status ?? 1, appIds: parseAppIds(row?.appIds) }
  dialogVisible.value = true
}

async function onPick(file: UploadFile) {
  if (!file.raw) return
  uploading.value = true
  try {
    editForm.value.image = await uploadImage(file.raw)
  } finally {
    uploading.value = false
  }
}

async function save() {
  if (!editForm.value.image) {
    ElMessage.warning('请上传图片')
    return
  }
  const data = { ...editForm.value, link: editForm.value.link?.trim() || null }
  if (editingId.value) {
    await api.updateBanner(editingId.value, data)
  } else {
    await api.createBanner(data)
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  load()
}

async function toggle(row: api.Banner) {
  await api.updateBanner(row.id, { image: row.image, link: row.link, sort: row.sort, status: row.status === 1 ? 0 : 1 })
  load()
}

async function remove(row: api.Banner) {
  await ElMessageBox.confirm('确定删除这张 Banner 吗？', '提示', { type: 'warning' })
  await api.deleteBanner(row.id)
  ElMessage.success('已删除')
  load()
}

const R = (r: unknown) => r as api.Banner
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <span class="muted">上架的 Banner 按排序显示在用户端首页（最多 5 张），建议尺寸 750×280。</span>
      <span class="spacer" />
      <el-button type="primary" icon="Plus" @click="openDialog()">新建 Banner</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满；点一行编辑 -->
    <el-table
      v-loading="loading"
      :data="list"
      table-layout="auto"
      class="banner-table"
      row-class-name="clickable"
      @row-click="(r: unknown) => openDialog(R(r))"
    >
      <el-table-column label="图片">
        <template #default="{ row: r }">
          <el-image :src="R(r).image" fit="cover" class="thumb" />
        </template>
      </el-table-column>
      <el-table-column label="跳转">
        <template #default="{ row: r }">
          <div class="link-cell">
            <div v-if="R(r).link" class="link clamp2" :title="R(r).link!">{{ R(r).link }}</div>
            <div v-else class="none">不跳转</div>
            <div class="meta">
              <el-tag :type="R(r).status === 1 ? 'success' : 'info'" size="small">{{ R(r).status === 1 ? '上架' : '下架' }}</el-tag>
              <span class="sub nowrap">#{{ R(r).id }} · 排序 {{ R(r).sort }}</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="显示在">
        <template #default="{ row: r }">
          <div class="scope clamp2">{{ appNames(parseAppIds(R(r).appIds), apps) }}</div>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑 Banner' : '新建 Banner'" width="540px">
      <el-form :model="editForm" label-width="80px">
        <el-form-item label="图片" required>
          <div class="image-field">
            <el-image v-if="editForm.image" :src="editForm.image" fit="cover" class="preview" />
            <el-upload :auto-upload="false" :show-file-list="false" accept="image/png,image/jpeg,image/webp,image/gif" :on-change="onPick">
              <el-button :loading="uploading" icon="Upload">{{ editForm.image ? '更换图片' : '上传图片' }}</el-button>
            </el-upload>
          </div>
        </el-form-item>
        <el-form-item label="跳转">
          <el-input v-model="editForm.link" placeholder="选填：/pages/bank/detail?bankId=1 或 https://..." />
          <div class="tip">站内页面以 /pages/ 开头；https 外链仅网页版可打开，小程序里会复制链接。</div>
        </el-form-item>
        <el-form-item label="显示在">
          <AppScopeSelect v-model="editForm.appIds" :apps="apps" />
          <div class="tip">不选 = 所有小程序和网页端都显示。跳转到某个模块的题库时，只选显示这个模块的端，否则点进去打不开。</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="editForm.sort" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="editForm.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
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
.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.image-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.preview {
  width: 375px;
  height: 140px;
  border-radius: 6px;
}
.tip {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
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
.thumb {
  display: block;
  width: 140px;
  height: 52px;
  border-radius: 4px;
}
.link-cell {
  min-width: 140px;
}
.link {
  color: var(--admin-ink);
  line-height: 1.5;
}
.none {
  color: var(--admin-muted);
}
.meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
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
.banner-table :deep(.clickable) {
  cursor: pointer;
}
.banner-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
