/// <reference types="vite/client" />

declare module '*.vue' {
  import { DefineComponent } from 'vue'
  const component: DefineComponent<{}, {}, any>
  export default component
}

interface ImportMetaEnv {
  readonly VITE_API_BASE: string
  readonly VITE_ASSET_BASE?: string
  readonly VITE_ICP_NO?: string
}

/** 微信小程序原生 API（只在 #ifdef MP-WEIXIN 里用）：uni 没有封装虚拟支付 */
declare const wx: {
  requestVirtualPayment(options: {
    mode: 'short_series_goods' | 'short_series_coin'
    signData: string
    paySig: string
    signature: string
    success?: (res: { errMsg: string }) => void
    fail?: (err: { errCode?: number; errMsg?: string }) => void
  }): void
}
