import 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    icon?: string
    hidden?: boolean
    public?: boolean
    group?: string
    roles?: string[]
    /** 菜单角标：refunds 待审核退款数，withdrawals 待审核提现数 */
    badge?: 'refunds' | 'withdrawals'
  }
}
