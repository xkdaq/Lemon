/** 静态资源前缀：H5 走同域（开发期由 vite 代理 /uploads），小程序需要完整地址 */
const ASSET_BASE = import.meta.env.VITE_ASSET_BASE ?? ''

/**
 * 题干 / 解析 HTML 渲染前处理（rich-text 组件用）：
 * - 图片限制宽度，避免撑破屏幕；一般图片单独占一行，带 align="middle" 的是句中的公式小图，和文字排在同一行
 * - 材料题的材料（blockquote）加底色和色条
 * - 相对路径 /uploads/... 补上资源域名（小程序没有“同域”概念）
 * 后端保存时已做白名单过滤，这里不再处理安全问题。
 */
export function renderHtml(html?: string | null): string {
  if (!html) {
    return ''
  }
  return html
    .replace(/<img ([^>]*)>/g, (_, attrs: string) => /\balign="middle"/.test(attrs)
      ? `<img style="max-width:100%;height:auto;display:inline-block;vertical-align:middle;margin:0 1px;" ${attrs}>`
      : `<img style="max-width:100%;height:auto;display:block;margin:8px 0;" ${attrs}>`)
    // 材料题的材料：灰底 + 左侧色条，与小题题干区分开（rich-text 里的元素在小程序中无法用页面样式控制，只能内联）
    .replace(/<blockquote>/g, '<blockquote style="margin:0 0 12px;padding:10px 12px;background:var(--bg);border-left:3px solid var(--accent);border-radius:6px;color:var(--text);font-size:14px;line-height:1.7;">')
    .replace(/src="\/uploads\//g, `src="${ASSET_BASE}/uploads/`)
}

export interface StemParts {
  /** 材料题小题的材料（blockquote 里面的 HTML），没有材料时为空串 */
  material: string
  /** 材料之后的小题题干；没有材料时就是整个题干 */
  body: string
  /** 材料的短标识：同一份材料下的几道小题相同，换材料时变化 */
  key: string
  /** 材料较长（文字多或带图表），框内大概率要滚动 */
  long: boolean
}

/**
 * 把材料题小题的题干拆成「材料 + 小题题干」。
 * 导入时材料以 <blockquote> 放在每道小题的题干最前面（见后端 QuestionExcelService），
 * 练习页把材料单独放进限高、可在框内滚动的区域，免得长材料把选项挤到好几屏以外。
 */
export function splitMaterial(html?: string | null): StemParts {
  const src = html ?? ''
  const start = src.match(/^\s*<blockquote>/)
  if (!start) {
    return { material: '', body: src, key: '', long: false }
  }
  // 按嵌套层数找与开头配对的 </blockquote>
  const tag = /<(\/?)blockquote\b[^>]*>/g
  tag.lastIndex = start[0].length
  let depth = 1
  let m: RegExpExecArray | null
  while ((m = tag.exec(src))) {
    depth += m[1] ? -1 : 1
    if (depth === 0) {
      const material = src.slice(start[0].length, m.index)
      const body = src.slice(m.index + m[0].length)
      const text = material.replace(/<[^>]+>/g, '').replace(/\s+/g, '')
      let hash = 5381
      for (let i = 0; i < material.length; i++) {
        hash = ((hash << 5) + hash + material.charCodeAt(i)) | 0
      }
      return {
        material,
        body,
        key: `${material.length}-${hash >>> 0}`,
        long: text.length > 150 || /<(img|table)\b/i.test(material),
      }
    }
  }
  return { material: '', body: src, key: '', long: false }
}

/** 秒数格式化为 mm:ss 或 h:mm:ss */
export function formatSeconds(total: number): string {
  const s = Math.max(0, Math.floor(total))
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  return h ? `${h}:${pad(m)}:${pad(sec)}` : `${pad(m)}:${pad(sec)}`
}

/** 单个资源地址（图片 src 等）补上资源域名 */
export function assetUrl(url?: string | null): string {
  if (!url) return ''
  return url.startsWith('/uploads/') ? `${ASSET_BASE}${url}` : url
}
