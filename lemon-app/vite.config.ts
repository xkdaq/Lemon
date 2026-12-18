import { defineConfig, type Plugin } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'

// 本地后端地址，默认 8080；同时跑多个后端时可用环境变量 API_TARGET 指定（如 http://localhost:8081）
const API_TARGET = process.env.API_TARGET || 'http://localhost:8080'

/**
 * 构建给哪个小程序：MP_APPID=wx… npm run build:mp-weixin（dev:mp-weixin 也一样）。
 * 不传就用 manifest.json 里的（品牌配置包 brands/<品牌>/brand.json 的 mp.appid）。
 * 只改产物里 project.config.json 的 appid，微信开发者工具打开就是这个小程序，代码完全一样（后端靠请求头 X-App-Id 区分小程序）。
 */
function mpAppid(): Plugin {
  const appid = process.env.MP_APPID?.trim()
  if (appid && !/^wx[0-9a-z]{16}$/.test(appid)) {
    throw new Error(`MP_APPID 不对：${appid}（是 wx 开头的 18 位字符）`)
  }
  return {
    name: 'lemon:mp-appid',
    enforce: 'post',
    generateBundle(_, bundle) {
      if (!appid || process.env.UNI_PLATFORM !== 'mp-weixin') return
      const asset = bundle['project.config.json']
      if (asset?.type !== 'asset') return
      const json = JSON.parse(String(asset.source))
      json.appid = appid
      asset.source = JSON.stringify(json, null, 2)
      console.log(`\n小程序 AppID：${appid}（MP_APPID）\n`)
    },
  }
}

export default defineConfig({
  plugins: [uni(), mpAppid()],
  server: {
    port: 5174,
    // H5 开发时代理到本地后端；小程序端直接用 VITE_API_BASE 的完整地址
    proxy: {
      '/api': { target: API_TARGET, changeOrigin: true },
      '/uploads': { target: API_TARGET, changeOrigin: true },
    },
  },
})
