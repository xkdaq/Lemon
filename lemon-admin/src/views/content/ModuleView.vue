<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import * as api from '@/api/content'
import type { ExamModule } from '@/types/content'
import { useUserStore } from '@/stores/user'
import CategoryDrawer from './CategoryDrawer.vue'
import ModulePlanDrawer from './ModulePlanDrawer.vue'

const userStore = useUserStore()

const list = ref<ExamModule[]>([])
const categoryDrawer = ref<InstanceType<typeof CategoryDrawer>>()
const planDrawer = ref<InstanceType<typeof ModulePlanDrawer>>()
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    list.value = await api.listModules()
  } finally {
    loading.value = false
  }
}
onMounted(load)

// ---- 编辑弹窗 ----
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<api.ModuleSave>({ name: '', icon: '', sort: 0, status: 1, free: 0, grantOnly: 0, singleScore: 2, multiScore: 2 })

function openDialog(row?: ExamModule) {
  editingId.value = row?.id ?? null
  Object.assign(form, row ? { name: row.name, icon: row.icon, sort: row.sort, status: row.status, free: row.free ?? 0, grantOnly: row.grantOnly ?? 0, singleScore: Number(row.singleScore ?? 2), multiScore: Number(row.multiScore ?? 2) } : { name: '', icon: '', sort: 0, status: 1, free: 0, grantOnly: 0, singleScore: 2, multiScore: 2 })
  dialogVisible.value = true
}

async function save() {
  await formRef.value?.validate()
  if (editingId.value) {
    await api.updateModule(editingId.value, form)
  } else {
    await api.createModule(form)
  }
  ElMessage.success('保存成功')
  dialogVisible.value = false
  load()
}

async function remove(row: ExamModule) {
  await ElMessageBox.confirm(`确定删除模块「${row.name}」吗？`, '提示', { type: 'warning' })
  await api.deleteModule(row.id)
  ElMessage.success('已删除')
  load()
}

const R = (r: unknown) => r as ExamModule
</script>

<template>
  <div class="page-card">
    <div class="toolbar">
      <span>首页展示的大入口（如政治、教育学）。点「分类」管理模块下的分类（如强化刷题、冲刺刷题）。</span>
      <span class="spacer" />
      <el-button v-if="userStore.isSuperAdmin" type="primary" icon="Plus" @click="openDialog()">新建模块</el-button>
    </div>

    <!-- table-layout auto：列宽交给浏览器按内容分配，页面多宽都铺满 -->
    <el-table v-loading="loading" :data="list" table-layout="auto" class="module-table">
      <el-table-column label="模块">
        <template #default="{ row: r }">
          <div class="name">{{ R(r).name }}</div>
          <div class="meta">
            <el-tag :type="R(r).status === 1 ? 'success' : 'info'" size="small">{{ R(r).status === 1 ? '上架' : '下架' }}</el-tag>
            <el-tag v-if="R(r).grantOnly === 1 && R(r).free !== 1" type="warning" size="small" effect="plain">仅开通的用户可见</el-tag>
            <span class="sub nowrap">#{{ R(r).id }} · 排序 {{ R(r).sort }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="分值">
        <template #default="{ row: r }">
          <div class="nowrap">{{ Number(R(r).singleScore) }} / {{ Number(R(r).multiScore) }}</div>
          <div class="sub nowrap">单选 / 多选</div>
        </template>
      </el-table-column>
      <el-table-column label="收费">
        <template #default="{ row: r }">
          <el-tag :type="R(r).free === 1 ? 'success' : 'warning'" size="small">{{ R(r).free === 1 ? '免费' : '激活码激活' }}</el-tag>
          <div v-if="R(r).free !== 1" class="sub nowrap" :class="{ on: R(r).payEnabled === 1 }">
            小程序购买{{ R(r).payEnabled === 1 ? '已开启' : '未开启' }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="操作" :width="userStore.isSuperAdmin ? 200 : 64" align="right">
        <template #default="{ row: r }">
          <div class="ops">
            <el-button link type="primary" @click="categoryDrawer?.open(R(r))">分类</el-button>
            <template v-if="userStore.isSuperAdmin">
              <el-button v-if="R(r).free !== 1" link type="primary" @click="planDrawer?.open(R(r))">购买设置</el-button>
              <el-button link type="primary" @click="openDialog(R(r))">编辑</el-button>
              <el-button link class="muted-danger" @click="remove(R(r))">删除</el-button>
            </template>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑模块' : '新建模块'" width="460px">
      <el-form ref="formRef" :model="form" label-width="80px">
        <el-form-item label="名称" prop="name" :rules="{ required: true, message: '请输入名称' }">
          <el-input v-model="form.name" maxlength="32" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="form.icon" placeholder="图片 URL（文件上传在 M2 接入）" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="上架" inactive-text="下架" />
        </el-form-item>
        <el-form-item label="分值">
          <span class="score-label">单选 / 判断</span>
          <el-input-number v-model="form.singleScore" :min="0" :max="100" :step="0.5" :precision="1" controls-position="right" style="width: 110px" />
          <span class="score-label">多选</span>
          <el-input-number v-model="form.multiScore" :min="0" :max="100" :step="0.5" :precision="1" controls-position="right" style="width: 110px" />
          <div class="form-hint">每题分值；主观题不计分。模拟考试只考选择题，试卷满分 = 选择题分值之和。改了会重算该模块所有题目。</div>
        </el-form-item>
        <el-form-item label="收费">
          <el-radio-group v-model="form.free">
            <el-radio :value="0">收费（激活码激活）</el-radio>
            <el-radio :value="1">免费</el-radio>
          </el-radio-group>
          <div class="form-hint">免费模块所有用户都能直接刷；收费模块没激活时每章只能试做几题。收费模块可以在「购买设置」里开启小程序内购买。</div>
        </el-form-item>
        <el-form-item v-if="form.free === 0" label="谁能看到">
          <el-radio-group v-model="form.grantOnly">
            <el-radio :value="0">所有用户</el-radio>
            <el-radio :value="1">仅开通的用户</el-radio>
          </el-radio-group>
          <div class="form-hint">
            选「仅开通的用户」时，没开通或已到期的用户在首页、激活页、购买页都看不到这个模块，题库也打不开，适合给个别用户的定制题库。
            给用户开通：「模块用户」页点「开通用户」，或用户详情 →「模块权限」→ 开通；也可以发这个模块的激活码。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <CategoryDrawer ref="categoryDrawer" />
    <ModulePlanDrawer ref="planDrawer" @changed="load" />
  </div>
</template>

<style scoped>
.score-label {
  margin: 0 8px 0 0;
}
.score-label + .el-input-number + .score-label {
  margin-left: 16px;
}
.form-hint {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.nowrap {
  white-space: nowrap;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sub.on {
  color: var(--el-color-success);
}
/* 名称最多两行，允许换行计算，不会把列撑宽 */
.name {
  min-width: 96px;
  font-weight: 500;
  color: var(--admin-ink);
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-all;
}
.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 6px;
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
.module-table :deep(td.el-table__cell) {
  padding: 10px 0;
}
</style>
