<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as api from '@/api/operation'
import { getUserAccess, type UserAccess } from '@/api/access'
import { yuan } from '@/api/pay'
import { useMiniApps } from '@/api/miniApp'
import UserAccessDrawer from './UserAccessDrawer.vue'

/**
 * 用户详情：基本信息、学习、在线时长，下面分「开通模块 / 登录记录 / 订单」。
 * 手机号默认脱敏，点「查看」才取完整号码（后端记日志）。
 */
const route = useRoute()
const router = useRouter()
const apps = useMiniApps()

const userId = computed(() => Number(route.params.id))
const detail = ref<api.UserDetail | null>(null)
const loading = ref(false)
const tab = ref<'modules' | 'logins' | 'orders'>('modules')

async function load() {
  if (!userId.value) return
  loading.value = true
  try {
    detail.value = await api.getAppUserDetail(userId.value)
  } finally {
    loading.value = false
  }
}

const user = computed(() => detail.value?.user)
const fromLabel: Record<number, string> = { 1: '网页端注册', 2: '小程序注册' }
function appName(id: number | null | undefined) {
  if (id == null) return null
  return apps.value.find((a) => a.id === id)?.name ?? `#${id}`
}
const registerText = computed(() => {
  const u = user.value
  if (!u) return '-'
  const name = appName(u.registerAppId)
  const how = fromLabel[u.registerFrom] ?? ''
  return name ? `${name}${how ? `（${how}）` : ''}` : how || '不知道（老系统导入等）'
})

// ---------- 手机号 ----------
const fullPhone = ref<string | null>(null)
async function showPhone() {
  fullPhone.value = await api.getAppUserPhone(userId.value)
}
async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

// ---------- 修改密码 ----------
const PWD_CHARS = 'abcdefghjkmnpqrstuvwxyz23456789'
const pwd = reactive({ open: false, password: '', mustChange: true, saving: false })
function openPassword() {
  pwd.password = ''
  pwd.mustChange = true
  pwd.open = true
}
function randomPassword() {
  const buf = new Uint32Array(8)
  crypto.getRandomValues(buf)
  pwd.password = Array.from(buf, (n) => PWD_CHARS[n % PWD_CHARS.length]).join('')
}
async function savePassword() {
  const p = pwd.password.trim()
  if (p.length < 6 || p.length > 32) return ElMessage.warning('密码长度需为 6-32 位')
  pwd.saving = true
  try {
    await api.setAppUserPassword(userId.value, { password: p, mustChange: pwd.mustChange })
    ElMessage.success('密码已修改，用户所有设备已下线')
    pwd.open = false
    load()
  } finally {
    pwd.saving = false
  }
}

// ---------- 启用 / 禁用 ----------
async function toggle() {
  const u = user.value
  if (!u) return
  const disable = u.status === 1
  if (disable) {
    await ElMessageBox.confirm(`禁用后「${u.nickname ?? u.username}」会被立即下线且无法登录，确定吗？`, '提示', { type: 'warning' })
  }
  await api.updateAppUserStatus(u.id, disable ? 0 : 1)
  ElMessage.success(disable ? '已禁用' : '已启用')
  load()
}

const toNotes = () =>
  router.push({ name: 'notes', query: { userId: userId.value, name: user.value?.nickname || user.value?.username || '' } })
const toDistributor = () =>
  router.push({ path: '/operation/distributors', query: { add: userId.value, kw: user.value?.username ?? '' } })
const toOrders = () => router.push({ path: '/operation/orders', query: { kw: user.value?.username ?? '' } })
const toUser = (id: number) => router.push({ name: 'appUserDetail', params: { id } })

// ---------- 在线时长柱状图 ----------
const bars = computed(() => {
  const days = detail.value?.online.days ?? []
  const max = Math.max(60, ...days.map((d) => d.seconds))
  return days.map((d) => ({ ...d, h: d.seconds ? Math.max(4, Math.round((d.seconds / max) * 100)) : 0 }))
})

// ---------- 标签页：开通模块 / 登录记录 / 订单 ----------
const access = ref<UserAccess | null>(null)
const accessOpen = ref(false)
const logins = ref<api.LoginRecord[]>([])
const loginTotal = ref(0)
const loginPage = reactive({ pageNum: 1, pageSize: 20 })
const orders = ref<api.UserOrder[] | null>(null)
const tabLoading = ref(false)

async function loadTab() {
  if (!userId.value) return
  tabLoading.value = true
  try {
    if (tab.value === 'modules') access.value = await getUserAccess(userId.value)
    else if (tab.value === 'logins') {
      const r = await api.pageAppUserLogins(userId.value, loginPage)
      logins.value = r.list
      loginTotal.value = r.total
    } else orders.value = await api.listAppUserOrders(userId.value)
  } finally {
    tabLoading.value = false
  }
}

function moduleState(m: { active: boolean; free: boolean; expireAt: string | null }) {
  if (m.free) return { text: '免费', type: 'info' as const }
  if (m.active) return { text: '有效', type: 'success' as const }
  return m.expireAt ? { text: '已过期', type: 'warning' as const } : { text: '未开通', type: 'info' as const }
}
const shownModules = computed(() => access.value?.modules ?? [])

const PLATFORM: Record<string, string> = { ios: 'iOS', android: 'Android', harmony: '鸿蒙', windows: 'Windows', mac: 'Mac', linux: 'Linux', devtools: '开发者工具' }
const orderState = (s: number) => (s === 1 ? 'success' : s === 0 ? 'warning' : s === 2 ? 'info' : 'danger')

// 换了用户（比如点邀请人跳过去）就全部重新取；放在最后，上面的状态都已声明
watch(
  userId,
  () => {
    detail.value = null
    fullPhone.value = null
    access.value = null
    logins.value = []
    orders.value = null
    loginPage.pageNum = 1
    load()
    loadTab()
  },
  { immediate: true },
)
watch(tab, () => loadTab())

const M = (r: unknown) => r as { moduleName: string; active: boolean; free: boolean; expireAt: string | null }
const L = (r: unknown) => r as api.LoginRecord
const O = (r: unknown) => r as api.UserOrder
</script>

<template>
  <div v-loading="loading && !detail" class="detail">
    <div class="page-card">
      <div class="toolbar">
        <el-button icon="ArrowLeft" @click="router.push({ name: 'appUsers' })">返回</el-button>
        <span class="spacer" />
        <template v-if="user">
          <el-button @click="openPassword">修改密码</el-button>
          <el-button @click="accessOpen = true">模块权限</el-button>
          <el-button @click="toNotes">笔记</el-button>
          <el-button v-if="!detail?.dist.distributor" @click="toDistributor">设为分销</el-button>
          <el-button :type="user.status === 1 ? 'danger' : 'primary'" plain @click="toggle">
            {{ user.status === 1 ? '禁用' : '启用' }}
          </el-button>
        </template>
      </div>

      <template v-if="detail && user">
        <div class="profile">
          <el-avatar :size="48" :src="user.avatar || undefined">{{ (user.nickname || user.username || '?').slice(0, 1) }}</el-avatar>
          <div class="who">
            <div class="name">
              {{ user.nickname || user.username }}
              <el-tag :type="user.status === 1 ? 'success' : 'danger'" size="small">{{ user.status === 1 ? '正常' : '禁用' }}</el-tag>
              <el-tag v-if="detail.dist.distributor" size="small">分销用户</el-tag>
              <el-tag v-if="user.mustChangePassword === 1" type="warning" size="small">登录后需改密码</el-tag>
            </div>
            <div class="sub">{{ user.username }} · ID {{ user.id }}</div>
          </div>
        </div>

        <el-descriptions :column="3" border size="small" class="info">
          <el-descriptions-item label="手机号">
            <template v-if="fullPhone">
              {{ fullPhone }} <el-button link type="primary" @click="copy(fullPhone)">复制</el-button>
            </template>
            <template v-else>
              {{ user.phone || '-' }}
              <el-button v-if="user.phone" link type="primary" @click="showPhone">查看</el-button>
            </template>
          </el-descriptions-item>
          <el-descriptions-item label="注册来源">{{ registerText }}</el-descriptions-item>
          <el-descriptions-item label="最近使用">{{ appName(user.lastAppId) ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="注册时间">{{ user.createdAt }}</el-descriptions-item>
          <el-descriptions-item label="最近登录">
            <span :title="user.lastLoginAt ?? ''">{{ api.relTime(user.lastLoginAt) }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="密码">{{ user.hasPassword ? '已设置' : '未设置（微信授权注册）' }}</el-descriptions-item>
          <el-descriptions-item label="微信绑定">
            {{ detail.wxBinds.length ? detail.wxBinds.map((b) => b.appName).join('、') : '未绑定' }}
          </el-descriptions-item>
          <el-descriptions-item label="邀请人">
            <el-button v-if="detail.inviter" link type="primary" @click="toUser(detail.inviter.id)">
              {{ detail.inviter.nickname || detail.inviter.username || `#${detail.inviter.id}` }}
            </el-button>
            <span v-else>无</span>
          </el-descriptions-item>
          <el-descriptions-item label="邀请注册">{{ detail.dist.inviteeCount }} 人</el-descriptions-item>
        </el-descriptions>
      </template>
    </div>

    <template v-if="detail">
      <div class="page-card">
        <div class="card-title">学习</div>
        <div class="stats">
          <div class="stat"><div class="stat-label">累计作答</div><div class="stat-value">{{ detail.study.answerTotal }}</div></div>
          <div class="stat"><div class="stat-label">正确率</div><div class="stat-value">{{ detail.study.answerTotal ? `${detail.study.accuracy}%` : '-' }}</div></div>
          <div class="stat"><div class="stat-label">做过的题</div><div class="stat-value">{{ detail.study.questionTotal }}</div></div>
          <div class="stat"><div class="stat-label">错题 / 收藏 / 笔记</div><div class="stat-value">{{ detail.study.wrongCount }} / {{ detail.study.favoriteCount }} / {{ detail.study.noteCount }}</div></div>
          <div class="stat">
            <div class="stat-label">活跃天数</div>
            <div class="stat-value">{{ detail.study.activeDays }}</div>
            <div class="sub nowrap">最近 {{ detail.study.lastActiveDay?.slice(5) ?? '-' }}</div>
          </div>
          <div class="stat"><div class="stat-label">连续做题</div><div class="stat-value">{{ detail.study.streakDays }} 天</div></div>
        </div>
      </div>

      <div class="page-card">
        <div class="card-title">
          在线时长
          <span class="sub">按请求间隔估算：两次请求不超过 5 分钟算在线；功能上线后开始统计</span>
        </div>
        <div class="stats">
          <div class="stat"><div class="stat-label">今天</div><div class="stat-value">{{ api.duration(detail.online.today) }}</div></div>
          <div class="stat"><div class="stat-label">近 7 天</div><div class="stat-value">{{ api.duration(detail.online.last7) }}</div></div>
          <div class="stat"><div class="stat-label">近 30 天</div><div class="stat-value">{{ api.duration(detail.online.last30) }}</div></div>
          <div class="stat"><div class="stat-label">累计</div><div class="stat-value">{{ api.duration(detail.online.total) }}</div></div>
        </div>
        <div class="bars">
          <div v-for="b in bars" :key="b.date" class="bar" :title="`${b.date} · ${b.seconds ? api.duration(b.seconds) : '没在线'}`">
            <div class="fill" :style="{ height: `${b.h}%` }" />
          </div>
        </div>
        <div class="bar-axis">
          <span>{{ bars[0]?.date.slice(5) }}</span>
          <span>{{ bars[15]?.date.slice(5) }}</span>
          <span>今天</span>
        </div>
      </div>

      <div class="page-card">
        <el-tabs v-model="tab">
          <el-tab-pane label="开通模块" name="modules">
            <div class="tab-bar">
              <span class="sub">开通、延长、取消和变更记录在「模块权限」里操作</span>
              <el-button size="small" @click="accessOpen = true">模块权限</el-button>
            </div>
            <el-table v-loading="tabLoading" :data="shownModules" border size="small">
              <el-table-column prop="moduleName" label="模块" min-width="140" />
              <el-table-column label="状态" width="90">
                <template #default="{ row: r }">
                  <el-tag :type="moduleState(M(r)).type" size="small">{{ moduleState(M(r)).text }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="到期时间" width="170">
                <template #default="{ row: r }">{{ M(r).free ? '-' : (M(r).expireAt ?? '-') }}</template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`登录记录（${detail.loginCount}）`" name="logins">
            <el-table v-loading="tabLoading" :data="logins" border size="small" empty-text="还没有登录记录（功能上线后开始记录）">
              <el-table-column prop="createdAt" label="时间" width="152" />
              <el-table-column label="端 / 方式" width="124">
                <template #default="{ row: r }">
                  <div>{{ L(r).appName ?? '-' }}</div>
                  <div class="sub">{{ L(r).method }}</div>
                </template>
              </el-table-column>
              <el-table-column label="设备" min-width="150">
                <template #default="{ row: r }">
                  <div :title="L(r).userAgent ?? ''">{{ L(r).device || (L(r).platform ? PLATFORM[L(r).platform!] ?? L(r).platform : '-') }}</div>
                  <div class="sub">{{ L(r).os ?? '' }}</div>
                </template>
              </el-table-column>
              <el-table-column label="客户端" width="120">
                <template #default="{ row: r }">{{ L(r).client ?? '-' }}</template>
              </el-table-column>
              <el-table-column prop="ip" label="IP" width="128" />
            </el-table>
            <el-pagination
              v-model:current-page="loginPage.pageNum"
              :page-size="loginPage.pageSize"
              :total="loginTotal"
              layout="total, prev, pager, next"
              hide-on-single-page
              style="margin-top: 12px; justify-content: flex-end"
              @current-change="loadTab"
            />
          </el-tab-pane>

          <el-tab-pane :label="`订单（付款 ${detail.orders.paidCount} 笔）`" name="orders">
            <div class="tab-bar">
              <span class="sub">
                实付合计 ¥{{ yuan(detail.orders.paidAmount) }}<template v-if="detail.orders.refundAmount">，已退 ¥{{ yuan(detail.orders.refundAmount) }}</template>；最近 50 笔，含已关闭的
              </span>
              <el-button size="small" @click="toOrders">去订单管理</el-button>
            </div>
            <el-table v-loading="tabLoading" :data="orders ?? []" border size="small" empty-text="没有订单">
              <el-table-column prop="createdAt" label="下单时间" width="152" />
              <el-table-column label="套餐" min-width="160">
                <template #default="{ row: r }">
                  <div>{{ O(r).moduleName }}「{{ O(r).planName }}」</div>
                  <div class="sub">{{ O(r).orderNo }}</div>
                </template>
              </el-table-column>
              <el-table-column label="金额" width="96">
                <template #default="{ row: r }">
                  ¥{{ yuan(O(r).paidAmount ?? O(r).amount) }}
                  <div v-if="O(r).refundAmount" class="sub">退 ¥{{ yuan(O(r).refundAmount) }}</div>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="96">
                <template #default="{ row: r }">
                  <el-tag :type="orderState(O(r).status)" size="small">{{ O(r).statusText }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="小程序 / 渠道" width="110">
                <template #default="{ row: r }">
                  <div>{{ O(r).appName || '-' }}</div>
                  <div class="sub">{{ O(r).payChannel === 2 ? '苹果' : O(r).payChannel === 1 ? '微信支付' : '' }}</div>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>

    <UserAccessDrawer :user-id="accessOpen ? userId : null" @close="accessOpen = false; tab === 'modules' && loadTab()" />

    <el-dialog v-model="pwd.open" title="修改密码" width="440px">
      <p class="tip">保存后原密码立即失效，用户所有设备下线。请把新密码告诉用户，可以用手机号或用户名登录。</p>
      <div class="pwd-row">
        <el-input v-model="pwd.password" placeholder="6-32 位" maxlength="32" />
        <el-button @click="randomPassword">随机生成</el-button>
        <el-button :disabled="!pwd.password" @click="copy(pwd.password)">复制</el-button>
      </div>
      <el-checkbox v-model="pwd.mustChange">用户用这个密码登录后，要求修改密码</el-checkbox>
      <template #footer>
        <el-button @click="pwd.open = false">取消</el-button>
        <el-button type="primary" :loading="pwd.saving" @click="savePassword">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.profile {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.who .name {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 18px;
  font-weight: 600;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  font-weight: normal;
}
.nowrap {
  white-space: nowrap;
}
.card-title {
  font-weight: 600;
  margin-bottom: 12px;
}
.card-title .sub {
  margin-left: 8px;
}
.stats {
  display: flex;
  gap: 12px;
}
.stat {
  flex: 1;
  min-width: 0;
  padding: 10px 14px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.stat-value {
  margin-top: 4px;
  font-size: 20px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.bars {
  display: flex;
  align-items: flex-end;
  gap: 3px;
  height: 72px;
  margin-top: 16px;
  padding-bottom: 2px;
  border-bottom: 1px solid var(--admin-border);
}
.bar {
  flex: 1;
  height: 100%;
  display: flex;
  align-items: flex-end;
}
.bar:hover {
  background: var(--admin-hover);
}
.fill {
  width: 100%;
  border-radius: 3px 3px 0 0;
  background: var(--admin-spark);
}
.bar-axis {
  display: flex;
  justify-content: space-between;
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tab-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.tip {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.pwd-row {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.pwd-row .el-button + .el-button {
  margin-left: 0;
}
</style>
