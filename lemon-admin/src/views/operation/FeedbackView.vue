<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as api from '@/api/operation'

const router = useRouter()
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

function openHandle(row: api.Feedback) {
  current.value = row
  Object.assign(form, { reply: row.reply ?? '', status: 1 })
  dialogVisible.value = true
}

async function save() {
  await api.handleFeedback(current.value!.id, { reply: form.reply.trim() || undefined, status: form.status })
  ElMessage.success('已保存')
  dialogVisible.value = false
  load()
}

/** 纠错：跳到题目管理并打开该题编辑 */
function editQuestion(row: api.Feedback) {
  router.push({ name: 'questions', query: { questionId: row.questionId } })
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
            <el-button v-if="R(r).questionId" link type="primary" @click.stop="editQuestion(R(r))">改题</el-button>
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

    <el-dialog v-model="dialogVisible" title="处理反馈" width="520px">
      <div v-if="current" class="detail">
        <div v-if="current.stemText" class="stem">题目 #{{ current.questionId }}：{{ current.stemText }}</div>
        <div>{{ current.content }}</div>
      </div>
      <el-form label-width="70px">
        <el-form-item label="回复">
          <el-input v-model="form.reply" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="选填，用户在“我的反馈”里可以看到" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">已处理</el-radio>
            <el-radio :value="0">待处理</el-radio>
          </el-radio-group>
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
.detail {
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
  padding: 12px;
  margin-bottom: 16px;
  line-height: 1.6;
}
</style>
