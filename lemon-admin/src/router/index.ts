import brand from '@/brand.json'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { getToken } from '@/utils/auth'
import { useUserStore } from '@/stores/user'
import { doneProgress, startProgress } from '@/utils/progress'
import AdminLayout from '@/layout/AdminLayout.vue'

/**
 * meta.title 菜单与标题；meta.icon Element Plus 图标名；meta.group 菜单分组；
 * meta.hidden 不出现在菜单（详情页用 meta.activeMenu 指定高亮哪个菜单）；meta.roles 允许访问的角色（不填表示所有管理员）。
 * 角色只控制前端显示，真正的权限由后端按路由校验。
 */
const SUPER = ['super_admin']

/**
 * 菜单分组（侧边栏里的可折叠分组），按这里的顺序显示；没有 group 的菜单排在最上面。
 * 分组下没有当前管理员能看的菜单时整组隐藏。
 */
export const MENU_GROUPS: { title: string; icon: string }[] = [
  { title: '内容', icon: 'Files' },
  { title: '用户', icon: 'User' },
  { title: '订单', icon: 'ShoppingCart' },
  { title: '分销', icon: 'Coin' },
  { title: '运营', icon: 'Promotion' },
  { title: '系统', icon: 'Tools' },
]

export const menuRoutes: RouteRecordRaw[] = [
  {
    path: 'dashboard',
    name: 'dashboard',
    component: () => import('@/views/dashboard/DashboardView.vue'),
    meta: { title: '工作台', icon: 'Odometer' },
  },
  {
    path: 'stats',
    name: 'stats',
    component: () => import('@/views/stats/StatsView.vue'),
    meta: { title: '数据统计', icon: 'TrendCharts', roles: SUPER },
  },
  {
    path: 'content/modules',
    name: 'modules',
    component: () => import('@/views/content/ModuleView.vue'),
    meta: { title: '模块管理', icon: 'Grid', group: '内容' },
  },
  {
    path: 'content/banks',
    name: 'banks',
    component: () => import('@/views/content/BankView.vue'),
    meta: { title: '题库管理', icon: 'Collection', group: '内容' },
  },
  {
    path: 'content/banks/:id',
    name: 'bankDetail',
    component: () => import('@/views/content/BankDetailView.vue'),
    meta: { title: '题库', hidden: true, group: '内容', activeMenu: '/content/banks' },
  },
  {
    path: 'content/paper-rules',
    name: 'paperRules',
    component: () => import('@/views/content/PaperRuleView.vue'),
    meta: { title: '组卷规则', icon: 'Tickets', group: '内容' },
  },
  {
    path: 'content/questions',
    name: 'questions',
    component: () => import('@/views/content/QuestionView.vue'),
    meta: { title: '题目搜索', icon: 'Search', group: '内容' },
  },
  {
    path: 'content/recite',
    name: 'recite',
    component: () => import('@/views/content/ReciteView.vue'),
    meta: { title: '背诵资料', icon: 'Reading', group: '内容' },
  },
  {
    path: 'content/ai-analyses',
    name: 'aiAnalyses',
    component: () => import('@/views/content/AiAnalysisView.vue'),
    meta: { title: 'AI 解析', icon: 'MagicStick', group: '内容' },
  },
  {
    path: 'operation/users',
    name: 'appUsers',
    component: () => import('@/views/operation/UserView.vue'),
    meta: { title: '用户管理', icon: 'Postcard', group: '用户', roles: SUPER },
  },
  {
    path: 'operation/users/:id',
    name: 'appUserDetail',
    component: () => import('@/views/operation/UserDetailView.vue'),
    meta: { title: '用户详情', hidden: true, group: '用户', roles: SUPER, activeMenu: '/operation/users' },
  },
  {
    path: 'operation/module-users',
    name: 'moduleUsers',
    component: () => import('@/views/operation/ModuleUserView.vue'),
    meta: { title: '模块用户', icon: 'UserFilled', group: '用户', roles: SUPER },
  },
  {
    path: 'operation/activation-codes',
    name: 'activationCodes',
    component: () => import('@/views/operation/ActivationCodeView.vue'),
    meta: { title: '激活码', icon: 'Key', group: '用户', roles: SUPER },
  },
  {
    path: 'operation/notes',
    name: 'notes',
    component: () => import('@/views/operation/NoteView.vue'),
    meta: { title: '题目笔记', icon: 'Notebook', group: '用户', roles: SUPER },
  },
  {
    path: 'operation/risk-alerts',
    name: 'riskAlerts',
    component: () => import('@/views/operation/RiskAlertView.vue'),
    meta: { title: '风险告警', icon: 'Warning', group: '用户', roles: SUPER },
  },
  {
    path: 'operation/orders',
    name: 'orders',
    component: () => import('@/views/operation/OrderView.vue'),
    meta: { title: '订单管理', icon: 'Document', group: '订单', roles: SUPER },
  },
  {
    path: 'operation/refunds',
    name: 'refunds',
    component: () => import('@/views/operation/RefundView.vue'),
    meta: { title: '退款申请', icon: 'RefreshLeft', group: '订单', roles: SUPER, badge: 'refunds' },
  },
  {
    path: 'operation/distributors',
    name: 'distributors',
    component: () => import('@/views/operation/DistributorView.vue'),
    meta: { title: '分销管理', icon: 'Share', group: '分销', roles: SUPER },
  },
  {
    path: 'operation/withdrawals',
    name: 'withdrawals',
    component: () => import('@/views/operation/WithdrawalView.vue'),
    meta: { title: '提现审核', icon: 'Wallet', group: '分销', roles: SUPER, badge: 'withdrawals' },
  },
  {
    path: 'operation/punch',
    name: 'punch',
    component: () => import('@/views/operation/PunchView.vue'),
    meta: { title: '打卡活动', icon: 'Calendar', group: '运营' },
  },
  {
    path: 'operation/punch/:id',
    name: 'punchDetail',
    component: () => import('@/views/operation/PunchDetailView.vue'),
    meta: { title: '活动详情', hidden: true, group: '运营', activeMenu: '/operation/punch' },
  },
  {
    path: 'operation/notices',
    name: 'notices',
    component: () => import('@/views/operation/NoticeView.vue'),
    meta: { title: '公告管理', icon: 'Bell', group: '运营', roles: SUPER },
  },
  {
    path: 'operation/banners',
    name: 'banners',
    component: () => import('@/views/operation/BannerView.vue'),
    meta: { title: 'Banner', icon: 'Picture', group: '运营', roles: SUPER },
  },
  {
    path: 'operation/feedback',
    name: 'feedback',
    component: () => import('@/views/operation/FeedbackView.vue'),
    meta: { title: '反馈处理', icon: 'ChatLineSquare', group: '运营' },
  },
  {
    path: 'operation/configs',
    name: 'configs',
    component: () => import('@/views/operation/ConfigView.vue'),
    meta: { title: '系统参数', icon: 'Setting', group: '系统', roles: SUPER },
  },
  {
    path: 'system/mini-apps',
    name: 'miniApps',
    component: () => import('@/views/system/MiniAppView.vue'),
    meta: { title: '小程序管理', icon: 'Iphone', group: '系统', roles: SUPER },
  },
  {
    // id 为 new 时是添加
    path: 'system/mini-apps/:id',
    name: 'miniAppEdit',
    component: () => import('@/views/system/MiniAppEditView.vue'),
    meta: { title: '小程序设置', hidden: true, group: '系统', roles: SUPER, activeMenu: '/system/mini-apps' },
  },
  {
    path: 'system/releases',
    name: 'releases',
    component: () => import('@/views/system/ReleaseView.vue'),
    meta: { title: '发布记录', icon: 'Flag', group: '系统', roles: SUPER },
  },
  {
    path: 'operation/sms-logs',
    name: 'smsLogs',
    component: () => import('@/views/operation/SmsLogView.vue'),
    meta: { title: '短信记录', icon: 'Message', group: '系统', roles: SUPER },
  },
  {
    path: 'system/admins',
    name: 'admins',
    component: () => import('@/views/system/AdminView.vue'),
    meta: { title: '管理员', icon: 'Avatar', group: '系统', roles: SUPER },
  },
]

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', public: true },
  },
  {
    path: '/',
    component: AdminLayout,
    redirect: '/dashboard',
    children: menuRoutes,
  },
  { path: '/:pathMatch(.*)*', redirect: '/dashboard' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 切换页面时显示顶部进度条（守卫里重定向会重新进入 beforeEach，所以用标记而不是计数）
let navigating = false
function navDone() {
  if (navigating) {
    navigating = false
    doneProgress()
  }
}
router.afterEach(navDone)
router.onError(navDone)

router.beforeEach(async (to) => {
  if (!navigating) {
    navigating = true
    startProgress()
  }
  document.title = `${to.meta.title ?? ''} - ${brand.adminName}`
  if (to.meta.public) {
    return
  }
  if (!getToken()) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  const userStore = useUserStore()
  if (!userStore.info) {
    try {
      await userStore.fetchInfo()
    } catch {
      // token 失效：回到登录页，登录后回到本来要去的页面
      return { name: 'login', query: { redirect: to.fullPath } }
    }
  }
  if (!userStore.canAccess(to.meta.roles)) {
    return { name: 'dashboard' }
  }
})

export default router
