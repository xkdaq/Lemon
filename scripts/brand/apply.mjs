#!/usr/bin/env node
/**
 * 把 brands/<品牌>/ 里的品牌配置写进用户端（lemon-app）和管理系统（lemon-admin）的源码，之后照常构建。
 *
 *   node scripts/brand/apply.mjs kaogong          切换到考公（改动源码里的品牌相关文件）
 *   node scripts/brand/apply.mjs kaoyan           切回考研（仓库里提交的就是考研的内容）
 *   node scripts/brand/apply.mjs kaoyan --check   只检查，不写文件；有差异时退出码为 1
 *
 * 写入的内容：
 *   - lemon-app/src/brand.json、lemon-admin/src/brand.json（页面里展示的名称、标语、分享标题等）
 *   - lemon-app/src/manifest.json（名称、描述、H5 标题、小程序 AppID）、pages.json（首页 / 默认导航栏标题）、theme.json
 *   - lemon-app/index.html、lemon-admin/index.html（网页标题、主题色）
 *   - lemon-app/.env.mp / .env.mp-dev（小程序接口域名）、两个 .env.production（ICP 备案号）
 *   - 图片：brands/<品牌>/app-static/ → lemon-app/src/static/，admin-public/ → lemon-admin/public/
 *
 * 品牌之间的差别只能放在 brands/ 配置包、服务器环境变量和后台「系统参数」里，业务代码里不写 if (品牌 == ...)。
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..')
const args = process.argv.slice(2)
const code = args.find((a) => !a.startsWith('--'))
const checkOnly = args.includes('--check')

if (!code) {
  const all = fs.readdirSync(path.join(ROOT, 'brands')).filter((d) => fs.existsSync(path.join(ROOT, 'brands', d, 'brand.json')))
  console.error(`用法：node scripts/brand/apply.mjs <品牌> [--check]\n可选品牌：${all.join('、')}`)
  process.exit(2)
}

const brandDir = path.join(ROOT, 'brands', code)
const brandFile = path.join(brandDir, 'brand.json')
if (!fs.existsSync(brandFile)) {
  console.error(`找不到 ${path.relative(ROOT, brandFile)}`)
  process.exit(2)
}
const brand = JSON.parse(fs.readFileSync(brandFile, 'utf8'))

// ---------- 校验 ----------
const required = ['code', 'name', 'adminName', 'description', 'slogan', 'shareTitle', 'themeColor']
const missing = required.filter((k) => typeof brand[k] !== 'string' || !brand[k].trim())
if (missing.length) fail(`brand.json 缺少字段：${missing.join('、')}`)
if (brand.code !== code) fail(`brand.json 的 code（${brand.code}）要和目录名（${code}）一致`)
if (!/^#[0-9a-fA-F]{6}$/.test(brand.themeColor)) fail('themeColor 要写成 #RRGGBB')
const appid = brand.mp?.appid ?? ''
if (appid && !/^wx[0-9a-z]{16}$/.test(appid)) fail('mp.appid 是 wx 开头的 18 位字符')
const apiOrigin = (brand.mp?.apiOrigin ?? '').replace(/\/+$/, '')
if (apiOrigin && !/^https:\/\/[^/]+$/.test(apiOrigin)) fail('mp.apiOrigin 要写成 https://域名（不带路径）')

// ---------- 计算每个文件的新内容 ----------
const changes = [] // { file, content: string | Buffer }

/** 页面里用到的品牌字段（不放 AppID 等构建配置） */
const pageBrand = {
  code: brand.code,
  name: brand.name,
  adminName: brand.adminName,
  logoEmoji: brand.logoEmoji ?? '',
  slogan: brand.slogan,
  shareTitle: brand.shareTitle,
}
const pageBrandJson = JSON.stringify(pageBrand, null, 2) + '\n'
setFile('lemon-app/src/brand.json', pageBrandJson)
setFile('lemon-admin/src/brand.json', pageBrandJson)

// manifest.json：只替换值，保留原有排版
patch('lemon-app/src/manifest.json', [
  [/^(\s*"name":\s*)"[^"]*"/m, `$1${q(brand.name)}`],
  [/^(\s*"description":\s*)"[^"]*"/m, `$1${q(brand.description)}`],
  [/("h5":\s*\{[^}]*?"title":\s*)"[^"]*"/s, `$1${q(brand.name)}`],
  [/("mp-weixin":\s*\{[^}]*?"appid":\s*)"[^"]*"/s, `$1${q(appid)}`],
])
patch('lemon-app/src/pages.json', [
  [/("path":\s*"pages\/index\/index",\s*"style":\s*\{\s*"navigationBarTitleText":\s*)"[^"]*"/, `$1${q(brand.name)}`],
  [/("globalStyle":\s*\{[^}]*?"navigationBarTitleText":\s*)"[^"]*"/s, `$1${q(brand.name)}`],
])
patch('lemon-app/index.html', [
  [/<title>[^<]*<\/title>/, `<title>${html(brand.name)}</title>`],
  [/(<meta name="apple-mobile-web-app-title" content=")[^"]*"/, `$1${html(brand.name)}"`],
  [/(<meta name="theme-color" content=")[^"]*"/, `$1${brand.themeColor}"`],
])
patch('lemon-admin/index.html', [[/<title>[^<]*<\/title>/, `<title>${html(brand.adminName)}</title>`]])

if (apiOrigin) {
  for (const f of ['lemon-app/.env.mp', 'lemon-app/.env.mp-dev']) {
    patch(f, [
      [/^VITE_API_BASE=.*$/m, `VITE_API_BASE=${apiOrigin}/api/app`],
      [/^VITE_ASSET_BASE=.*$/m, `VITE_ASSET_BASE=${apiOrigin}`],
    ])
  }
}
for (const f of ['lemon-app/.env.production', 'lemon-admin/.env.production']) {
  patch(f, [[/^VITE_ICP_NO=.*$/m, `VITE_ICP_NO=${brand.icpNo ?? ''}`]])
}

if (fs.existsSync(path.join(brandDir, 'theme.json'))) {
  setFile('lemon-app/src/theme.json', fs.readFileSync(path.join(brandDir, 'theme.json')))
}
copyDir('app-static', 'lemon-app/src/static')
copyDir('admin-public', 'lemon-admin/public')

// ---------- 写入 / 检查 ----------
const changed = changes.filter(({ file, content }) => {
  const abs = path.join(ROOT, file)
  return !fs.existsSync(abs) || !fs.readFileSync(abs).equals(Buffer.from(content))
})

if (checkOnly) {
  if (changed.length) {
    console.error(`源码和品牌「${brand.name}」（${code}）不一致：\n  ${changed.map((c) => c.file).join('\n  ')}`)
    process.exit(1)
  }
  console.log(`源码已是品牌「${brand.name}」（${code}）`)
  process.exit(0)
}
for (const { file, content } of changed) {
  const abs = path.join(ROOT, file)
  fs.mkdirSync(path.dirname(abs), { recursive: true })
  fs.writeFileSync(abs, content)
}
console.log(changed.length
  ? `已切换到品牌「${brand.name}」（${code}），改动 ${changed.length} 个文件：\n  ${changed.map((c) => c.file).join('\n  ')}`
  : `源码已是品牌「${brand.name}」（${code}），无需改动`)
if (changed.length && code !== 'kaoyan') {
  console.log('提示：仓库里提交的是考研（kaoyan）的内容，构建完不要提交这些改动；切回用 node scripts/brand/apply.mjs kaoyan')
}

// ---------- 工具 ----------
function fail(msg) {
  console.error(`[${code}] ${msg}`)
  process.exit(2)
}
/** JSON 字符串字面量 */
function q(s) {
  return dollar(JSON.stringify(s))
}
function html(s) {
  return dollar(s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;'))
}
/** 用作 String.replace 的替换串时，$ 要写成 $$ */
function dollar(s) {
  return s.replace(/\$/g, '$$$$')
}
function setFile(file, content) {
  changes.push({ file, content })
}
/** 按正则替换文件内容；正则必须命中，防止文件格式改了以后静默失效 */
function patch(file, rules) {
  const abs = path.join(ROOT, file)
  let s = fs.readFileSync(abs, 'utf8')
  for (const [re, rep] of rules) {
    if (!re.test(s)) fail(`${file} 里找不到要替换的内容：${re}`)
    s = s.replace(re, rep)
  }
  setFile(file, s)
}
/** 复制品牌目录下的图片（只覆盖同名文件，不删除目标目录里的其他文件） */
function copyDir(from, to) {
  const src = path.join(brandDir, from)
  if (!fs.existsSync(src)) return
  for (const f of walk(src)) {
    setFile(path.join(to, path.relative(src, f)), fs.readFileSync(f))
  }
}
function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = path.join(dir, e.name)
    if (e.name === '.DS_Store') return []
    return e.isDirectory() ? walk(p) : [p]
  })
}
