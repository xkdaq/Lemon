<script setup lang="ts">
import brand from '@/brand.json'
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteRecordRaw } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules, type MenuInstance } from 'element-plus'
import { MENU_GROUPS, menuRoutes } from '@/router'
import { useUserStore } from '@/stores/user'
import { changePassword } from '@/api/auth'
import { badges, refreshBadges } from '@/utils/menuBadges'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const logoUrl = `${import.meta.env.BASE_URL}icon-192.png`

// ---- 侧边栏 ----
const COLLAPSE_KEY = 'lemon-admin.sidebar-collapsed'
function readCollapsed() {
  try {
    return localStorage.getItem(COLLAPSE_KEY) === '1'
  } catch {
    return false
  }
}
const collapsed = ref(readCollapsed())
function toggleCollapse() {
  collapsed.value = !collapsed.value
  try {
    localStorage.setItem(COLLAPSE_KEY, collapsed.value ? '1' : '0')
  } catch {
    // 无痕模式等存不了，只影响下次打开的默认状态
  }
}

/** 菜单：没有分组的放最上面，其余按 MENU_GROUPS 的顺序分组；过滤掉隐藏和无权限的，空分组不显示 */
const visible = computed(() => menuRoutes.filter((r) => !r.meta?.hidden && userStore.canAccess(r.meta?.roles)))
const topItems = computed(() => visible.value.filter((r) => !r.meta?.group))
const groups = computed(() =>
  MENU_GROUPS.map((g) => ({ ...g, items: visible.value.filter((r) => r.meta?.group === g.title) })).filter(
    (g) => g.items.length > 0,
  ),
)

const activeMenu = computed(() => route.meta.activeMenu ?? route.path)
const activeGroup = computed(() => route.meta.group ?? '')
const menuRef = ref<MenuInstance>()
// 进入某个分组的页面时自动展开这个分组（比如从工作台点进风险告警）
watch(activeGroup, async (g) => {
  if (!g || collapsed.value) return
  await nextTick()
  menuRef.value?.open(g)
})

// 待审核退款 / 提现角标：超级管理员才看得到这些菜单；切页面时最多每分钟查一次
watch(() => route.path, () => {
  if (userStore.isSuperAdmin) refreshBadges(false)
}, { immediate: true })
const badgeOf = (r: RouteRecordRaw) => (r.meta?.badge ? badges[r.meta.badge] : 0)
const groupBadge = (items: RouteRecordRaw[]) => items.reduce((n, r) => n + badgeOf(r), 0)

// ---- 顶栏 ----
const breadcrumb = computed(() => [route.meta.group, route.meta.title].filter(Boolean) as string[])
const roleText = computed(() => (userStore.isSuperAdmin ? '超级管理员' : '录题员'))
const displayName = computed(() => userStore.info?.nickname ?? '管理员')

/** 「刷新」：只重新加载当前页面的数据（重建页面组件），不刷新整个网页 */
const reloadKey = ref(0)
const reloading = ref(false)
function reloadPage() {
  reloadKey.value++
  reloading.value = true
  setTimeout(() => (reloading.value = false), 500)
}

// ---- 预加载 ----
// 登录后空闲时把各页面的代码提前下载好，之后点菜单不用再等页面代码加载
onMounted(() => {
  const run = () => {
    for (const r of menuRoutes) {
      if (!userStore.canAccess(r.meta?.roles) || typeof r.component !== 'function') continue
      ;(r.component as () => Promise<unknown>)().catch(() => {})
    }
  }
  const idle = (window as Window & { requestIdleCallback?: (cb: () => void) => void }).requestIdleCallback
  if (idle) idle(run)
  else setTimeout(run, 1500)
})

async function handleLogout() {
  await ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' })
  await userStore.logout()
  router.replace({ name: 'login' })
}

// ---- 修改密码 ----
const pwdVisible = ref(false)
const pwdFormRef = ref<FormInstance>()
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const pwdRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码' }],
  newPassword: [{ required: true, min: 6, max: 32, message: '6-32 位' }],
  confirm: [{
    validator: (_r, v, cb) => (v === pwdForm.newPassword ? cb() : cb(new Error('两次输入不一致'))),
  }],
}

function openPwd() {
  Object.assign(pwdForm, { oldPassword: '', newPassword: '', confirm: '' })
  pwdVisible.value = true
}

async function savePwd() {
  await pwdFormRef.value?.validate()
  await changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
  ElMessage.success('密码已修改')
  pwdVisible.value = false
}
</script>

<template>
  <el-container class="layout">
    <el-aside :width="collapsed ? '64px' : '220px'" class="aside">
      <div class="logo" :class="{ mini: collapsed }">
        <img class="logo-mark" :src="logoUrl" :alt="brand.name" />
        <span v-show="!collapsed" class="logo-text">{{ brand.name }}</span>
      </div>
      <el-scrollbar class="menu-scroll">
        <el-menu
          ref="menuRef"
          class="side-menu"
          :default-active="activeMenu"
          :default-openeds="activeGroup ? [activeGroup] : []"
          :collapse="collapsed"
          :collapse-transition="false"
          router
        >
          <el-menu-item v-for="m in topItems" :key="m.path" :index="`/${m.path}`">
            <el-icon><component :is="m.meta?.icon" /></el-icon>
            <template #title>
              <span class="item-title">{{ m.meta?.title }}</span>
            </template>
          </el-menu-item>
          <el-sub-menu v-for="g in groups" :key="g.title" :index="g.title">
            <template #title>
              <el-icon><component :is="g.icon" /></el-icon>
              <span class="group-title">{{ g.title }}</span>
              <b v-if="groupBadge(g.items) > 0" class="count" :class="{ dot: collapsed }">{{ groupBadge(g.items) }}</b>
            </template>
            <el-menu-item v-for="m in g.items" :key="m.path" :index="`/${m.path}`">
              <el-icon><component :is="m.meta?.icon" /></el-icon>
              <template #title>
                <span class="item-title">{{ m.meta?.title }}</span>
                <b v-if="badgeOf(m) > 0" class="count">{{ badgeOf(m) > 99 ? '99+' : badgeOf(m) }}</b>
              </template>
            </el-menu-item>
          </el-sub-menu>
        </el-menu>
      </el-scrollbar>
    </el-aside>

    <el-container class="body">
      <el-header class="header" height="56px">
        <div class="header-left">
          <button class="icon-btn" :title="collapsed ? '展开菜单' : '收起菜单'" @click="toggleCollapse">
            <el-icon :size="18"><Expand v-if="collapsed" /><Fold v-else /></el-icon>
          </button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-for="(b, i) in breadcrumb" :key="i">
              <span :class="{ current: i === breadcrumb.length - 1 }">{{ b }}</span>
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="header-right">
          <button class="icon-btn" title="重新加载当前页面数据" @click="reloadPage">
            <el-icon :size="17" :class="{ spin: reloading }"><RefreshRight /></el-icon>
          </button>
          <el-dropdown trigger="click">
            <span class="user">
              <span class="avatar">{{ displayName.slice(0, 1) }}</span>
              <span class="user-meta">
                <span class="user-name">{{ displayName }}</span>
                <span class="user-role">{{ roleText }}</span>
              </span>
              <el-icon class="caret"><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item icon="Lock" @click="openPwd">修改密码</el-dropdown-item>
                <el-dropdown-item icon="SwitchButton" divided @click="handleLogout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <div :key="`${route.path}#${reloadKey}`" class="page-wrap">
              <component :is="Component" />
            </div>
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <el-dialog v-model="pwdVisible" title="修改密码" width="420px">
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="80px">
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password maxlength="32" />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirm">
          <el-input v-model="pwdForm.confirm" type="password" show-password maxlength="32" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" @click="savePwd">保存</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100%;
}

/* ---- 侧边栏 ---- */
.aside {
  display: flex;
  flex-direction: column;
  background: var(--admin-sidebar-bg);
  border-right: 1px solid var(--admin-border);
  transition: width 0.2s ease;
  overflow: hidden;
}
.logo {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 18px;
  flex-shrink: 0;
  border-bottom: 1px solid var(--admin-border);
}
.logo.mini {
  justify-content: center;
  padding: 0;
}
.logo-mark {
  display: block;
  width: 30px;
  height: 30px;
  border-radius: 8px;
  object-fit: cover;
  flex-shrink: 0;
}
.logo-text {
  font-size: 15.5px;
  font-weight: 650;
  color: var(--admin-ink);
  letter-spacing: 0.3px;
  white-space: nowrap;
}
.menu-scroll {
  flex: 1;
}
.side-menu {
  --el-menu-bg-color: transparent;
  --el-menu-hover-bg-color: var(--admin-hover);
  --el-menu-item-height: 40px;
  --el-menu-sub-item-height: 38px;
  --el-menu-text-color: var(--admin-secondary);
  --el-menu-active-color: var(--admin-ink);
  --el-menu-base-level-padding: 16px;
  --el-menu-level-padding: 14px;
  border-right: none;
  padding: 10px 0 16px;
}
.side-menu :deep(.el-menu-item),
.side-menu :deep(.el-sub-menu__title) {
  margin: 2px 10px;
  border-radius: 8px;
  font-size: 13.5px;
  transition: background 0.15s, color 0.15s;
}
.side-menu :deep(.el-sub-menu__title) {
  position: relative;
}
.side-menu :deep(.el-menu-item.is-active) {
  background: var(--admin-subtle);
  color: var(--admin-ink);
  font-weight: 600;
}
.side-menu:not(.el-menu--collapse) :deep(.el-menu-item.is-active)::after {
  content: '';
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--admin-spark);
  margin-left: 6px;
  flex-shrink: 0;
}
.side-menu :deep(.el-sub-menu.is-active > .el-sub-menu__title) {
  color: var(--admin-ink);
  font-weight: 600;
}
.side-menu :deep(.el-menu--inline) {
  background: transparent;
}
.side-menu.el-menu--collapse :deep(.el-menu-item),
.side-menu.el-menu--collapse :deep(.el-sub-menu__title) {
  margin: 2px 10px;
  padding: 0 !important;
  justify-content: center;
}
.group-title,
.item-title {
  flex: 1;
}
.count {
  min-width: 18px;
  height: 18px;
  padding: 0 6px;
  margin-right: 4px;
  border-radius: 9px;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  line-height: 18px;
  text-align: center;
  box-sizing: border-box;
}
.count.dot {
  position: absolute;
  top: 9px;
  right: 10px;
  min-width: 8px;
  width: 8px;
  height: 8px;
  padding: 0;
  margin: 0;
  font-size: 0;
}

/* ---- 顶栏 ---- */
.body {
  min-width: 0;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px 0 12px;
  background: rgba(255, 255, 255, 0.88);
  backdrop-filter: saturate(180%) blur(8px);
  border-bottom: 1px solid var(--admin-border);
}
.header-left,
.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
}
.icon-btn {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--el-text-color-regular);
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}
.icon-btn:hover {
  background: var(--admin-hover);
  color: var(--el-text-color-primary);
}
.icon-btn:active {
  transform: scale(0.94);
}
.spin {
  animation: spin 0.5s linear;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.current {
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.user {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 8px 4px 4px;
  border-radius: 10px;
  cursor: pointer;
  outline: none;
  transition: background 0.15s;
}
.user:hover {
  background: var(--admin-hover);
}
.avatar {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--admin-spark-soft);
  color: var(--admin-spark-text);
  border: 1px solid rgba(78, 107, 24, 0.14);
  font-weight: 600;
  font-size: 13.5px;
}
.user-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}
.user-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.user-role {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.caret {
  color: var(--el-text-color-secondary);
}

/* ---- 内容区 ---- */
.main {
  padding: 20px;
  background: var(--admin-page-bg);
}
.page-wrap {
  min-height: 100%;
}
.page-enter-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}
.page-enter-from {
  opacity: 0;
  transform: translateY(6px);
}
</style>
