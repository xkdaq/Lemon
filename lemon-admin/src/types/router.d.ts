import 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    icon?: string
    hidden?: boolean
    public?: boolean
    group?: string
    /** 隐藏的详情页：侧边栏高亮哪个菜单（如题库详情高亮「题库管理」） */
    activeMenu?: string
    roles?: string[]
    /** 菜单角标：refunds 待审核退款数，withdrawals 待审核提现数 */
    badge?: 'refunds' | 'withdrawals'
  }
}
