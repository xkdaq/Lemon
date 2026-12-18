# 柠檬题海

考研政治 / 教育学刷题产品：**网页端（H5）和微信小程序**用同一套用户端代码，加上管理系统和官网。最初的规划见 [docs/项目规划.md](docs/项目规划.md)。

| 目录 | 说明 | 技术栈 | 本地地址 |
|---|---|---|---|
| `lemon-server` | 后端接口 | Java 17 · Spring Boot 4.1 · MyBatis-Plus · Sa-Token · Flyway · MySQL · Redis | http://localhost:8080（接口文档 `/swagger-ui.html`） |
| `lemon-admin` | 管理系统 | Vue 3 · Vite · Element Plus · Pinia | http://localhost:5173 |
| `lemon-app` | 用户端 | uni-app（Vue 3）：`build:h5` 出网站，`build:mp-weixin` 出小程序 | http://localhost:5174 |
| `lemon-site` | 官网（静态页） | 纯 HTML，宝塔直接托管 | 直接打开 `index.html` |

其他目录：`brands/` 品牌配置包，`deploy/` 部署（Docker Compose、Nginx 模板、备份、发布脚本 `ship.py`），`scripts/` 脚本（品牌切换、端到端回归、老系统题库同步、批量开通），`docs/` 文档。

## 文档

| 文档 | 内容 |
|---|---|
| [docs/部署指南.md](docs/部署指南.md) | 部署、运维、备份、小程序上线、多品牌 |
| [docs/账号与登录.md](docs/账号与登录.md) | 注册登录、小程序绑定微信与静默登录 |
| [docs/模块激活.md](docs/模块激活.md) | 模块收费、试做、激活码、后台开通、赠送 |
| [docs/支付与订单.md](docs/支付与订单.md) | 小程序内购买（微信虚拟支付）、订单、退款、微信后台配置 |
| [docs/支付上线配置.md](docs/支付上线配置.md) | 支付上线操作手册：微信后台配置、建套餐、体验版测试、提审 |
| [docs/猴哥题海支付配置.md](docs/猴哥题海支付配置.md) | 第二个小程序（猴哥题海）开通虚拟支付的操作手册，后加小程序照着做 |
| [docs/分销.md](docs/分销.md) | 一级分销：分销用户、邀请绑定、分成、手动提现 |
| [docs/多小程序.md](docs/多小程序.md) | 一套后台接多个小程序：小程序管理、各端显示哪些模块、用户来源、发布记录、上线第二个小程序 |
| [docs/项目规划.md](docs/项目规划.md) | 最初的整体规划（表结构和接口以代码为准） |

## 部署

见 [docs/部署指南.md](docs/部署指南.md)：`deploy/` 下 `cp .env.example .env` 填好域名和密码、放好证书后 `docker compose up -d --build`。
一台机器部署多个品牌时每个品牌一份 `deploy/brands/<品牌>.env`，用 `./release.sh <品牌>` 构建启动、`./compose.sh <品牌> …` 执行其他命令、`./backup.sh <品牌>` 备份（指南第 11 节）。
部署或更新后用 `scripts/e2e/regression.py` 跑一遍端到端回归。

## 多品牌（同一套代码部署考研、考公……）

- 品牌配置包在 `brands/<品牌>/`：`brand.json`（名称、标语、分享标题、主题色、ICP、小程序 AppID 和接口域名）、`app-static/`（用户端 logo、底部栏图标）、`admin-public/`（后台图标）、`theme.json`
- 构建别的品牌前先 `node scripts/brand/apply.mjs <品牌>`，它把品牌写进 manifest.json、pages.json、index.html、.env.* 和 `src/brand.json`；**仓库里提交的是考研（kaoyan）**，构建完用 `node scripts/brand/apply.mjs kaoyan` 切回，`--check` 只检查不写
- 后端：环境变量 `BRAND_NAME`（飞书日报等）；系统参数 `app.home_slogan` / `app.share_title`（留空用品牌默认）、`app.register_gift_modules`（注册赠送的模块，留空 = 全部）；每个品牌的小程序 AppID / AppSecret、虚拟支付 OfferID / AppKey、消息推送 Token 在各自后台的「小程序管理」里（一个品牌也可以接多个小程序，共用题库和账号，见 [docs/多小程序.md](docs/多小程序.md)）
- 「恢复老系统错题」只在导入过老系统数据（`legacy_user` 有数据）的实例显示
- 代码里不写 `if (品牌 == …)`：品牌差异只放在配置包、环境变量和系统参数里

## 内容层级

```
模块（政治 / 教育学）
└── 题库
    ├── 科目型：题库 → 科目（马原、毛中特…）→ 章节 → 题目
    └── 试卷型：题库 → 章节（每章 = 一套模拟卷，可设时长/总分）→ 题目
```

按**模块**收费：模块可设为免费；收费模块通过激活码、小程序内购买、后台开通或赠送开通，没开通时每章可以试做前几题。

## 本地启动

**环境**：JDK 17+、Node 20+、MySQL 8+、Redis 7+（没有本地 MySQL/Redis 可用根目录 `docker-compose.yml`）。Maven 不用装，后端自带 `mvnw`。

1. 后端（首次启动会自动建库 `lemon`、执行 Flyway 建表、初始化“政治 / 教育学”两个模块和管理员账号）

   ```bash
   cd lemon-server && ./mvnw spring-boot:run
   ```

   数据库 / Redis 连接通过环境变量覆盖：`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`。

2. 管理系统（开发服务器把 `/api` 代理到 8080）

   ```bash
   cd lemon-admin && npm install && npm run dev
   ```

   初始账号 `admin` / `admin123`（由 `ADMIN_INIT_USERNAME` / `ADMIN_INIT_PASSWORD` 控制，仅在没有任何管理员时创建，**上线前务必修改**）。

3. 用户端 H5

   ```bash
   cd lemon-app && npm install && npm run dev:h5
   ```

   小程序：`npm run dev:mp-weixin`（联调）/ `npm run build:mp-weixin`（正式包），用微信开发者工具导入 `lemon-app/dist/dev/mp-weixin` 或 `dist/build/mp-weixin`。给第二个小程序构建时在前面加 `MP_APPID=wx…`（见 [docs/多小程序.md](docs/多小程序.md)）。
   联调默认连线上接口；要连本机后端，新建 `lemon-app/.env.mp-dev.local` 写 `VITE_API_BASE=http://<本机局域网IP>:8080/api/app` 和 `VITE_ASSET_BASE=http://<本机局域网IP>:8080`，开发者工具里勾选「不校验合法域名」。
   不要建 `.env.mp.local`：它会覆盖正式包的接口地址。

## 后端约定

- 路由：用户端 `/api/app/**`，管理端 `/api/admin/**`，两套 Sa-Token 登录体系（`StpAppUtil` / `StpAdminUtil`）互不通用
- 用户端免登录接口（`WebConfig.APP_PUBLIC`）：`/api/app/auth/**`、`/home`、`/app-config`、`/access`、`/modules/**`（含套餐）、`/banks/**`（目录浏览）、`/punch-camps/**`、`/documents/**`、`/service-info`、`/recite/**`；其余需登录
- 微信消息推送 `/api/wx/message/{appid}` 不在两套登录体系里，靠签名校验（见 [docs/支付与订单.md](docs/支付与订单.md)）
- 响应：HTTP 一律 200，`{ code, msg, data }`，`code=0` 成功、`401` 未登录、`400` 参数错误、`1000` 业务错误、`1010` 模块未开通（`data` 带模块，前端引导去购买或激活）
- 表结构变更：新增 `src/main/resources/db/migration/V{n}__xxx.sql`，**不要修改已执行过的脚本**
- 主键自增 BIGINT；内容表逻辑删除（`deleted`），收藏 / 错题 / 答题记录不做逻辑删除
- 管理端角色：`super_admin` 全部权限；`editor`（录题员）只能管题库 / 科目 / 章节 / 题目，模块只读，不能管账号。启动时若没有启用的超级管理员，会自动把最早的管理员设为超级管理员
- 题目规则（`QuestionNormalizer`）：单选 2~8 个选项且只有 1 个答案；多选答案规范成去重升序（如 `ABD`，容忍 `a,b d` 写法）；判断题可不填选项（默认 A 正确 / B 错误），答案可写 对/错/√/×；主观题不能有选项、解析即参考答案必填
- 题量 `question_count` 为冗余字段：章节 = 上架题目数，题库 = 上架章节题量之和，题目或章节变动后由 `QuestionCountService` 重算
- 富文本：题干、解析存 HTML，保存前经 `HtmlUtil.sanitize`（jsoup 白名单）过滤，防止存储型 XSS；用户端可以直接渲染
- 上传：`POST /api/admin/files/upload` 只收 PNG / JPG / GIF / WEBP（按文件头判断，拒绝 SVG），开发期存 `lemon-server/uploads/`，经 `/uploads/**` 访问；上线换对象存储时新增 `FileStorage` 实现即可
- Excel 导入：先选题库（可再选章节）；全有或全无，任何一行出错都不导入，返回行号和原因；未选章节时按“科目 / 章节”列名称归类，不存在的自动创建。导出格式与模板一致，可直接改完再导入
- 做题会话（`PracticeService`）：同一章节同一模式有未完成会话时续做（`restart=true` 重新开始）；练习每题提交即判、同一会话每题只判一次；考试只存草稿、交卷统一判分，服务端控制时长（超时 60 秒宽限后任何访问都自动交卷）；背题不产生记录
- 作答副作用（`AnswerRecorder`）：写答题明细 → 错题集（答错加入、连对 N 次移出，N 为系统参数）→ 重算章节进度（已做 = 做过的不同题数，答对 = 最近一次作答正确的题数）
- 错题重练 / 收藏练习（模式 4 / 5）：按范围取仍上架的题（最多 200 题）新建会话，同模式未完成的旧会话标记放弃；判题与练习模式相同，错题重练中答对会累计连对次数
- 反馈：每人每天最多 20 条；录题员也可处理反馈（题目纠错可一键跳到题目编辑）
- 测试：`./mvnw test`
- 小程序内购买（`biz/pay`，表 `module_plan` / `pay_order` / `pay_refund`）：微信虚拟支付（道具直购），套餐价格必须和微信道具一致；发货以消息推送 `/api/wx/message`（不需要登录，api 域名 Nginx 放行 `/api/wx/`）为准，前端轮询查单和每 5 分钟对账兜底，`fulfill` 锁订单幂等；用户默认不能自助退款（虚拟商品，客服在后台退），全额退款收回该订单开通的时长。开发环境 mock 模式可模拟支付。详见 [docs/支付与订单.md](docs/支付与订单.md)
- 背诵模块（`biz/recite`，表 `recite_book` / `recite_item` / `recite_trap_mark`）：独立于题库，不改题目数据，免费开放。用户端 `/api/app/recite/**` 免登录，“错误说法已掌握”标记 `/api/app/recite-marks` 需登录，按 资料 + 套 + 题号 + 第几条 记录，重新导入资料后仍有效。管理端「背诵资料」导入 JSON（由背诵网站的 `export_lemon.py` 生成），可选一个题库按题干只读对照，用于用户端“去刷这套”

## 功能

**用户端（网页 + 小程序）**
- 首页：今日作答、公告、Banner、继续上次练习；题库列表（按模块和分类）
- 做题：练习（即时判题）、背题、模拟考试（服务端计时、交卷判分）；答题卡、左右滑动、全站作答次数和正确率；结果页、查看解析、续做、章节进度、试卷最近成绩
- 错题集 / 收藏集（按模块 → 题库 → 章节分组，可按范围重练）、题目笔记（文字 + 图片）、每日打卡、背诵（按套背 / 考点 / 易混辨析 / 错误说法）
- 我的：做题统计、我的模块（激活码 / 小程序内购买）、我的订单、分销中心（只对分销用户显示：邀请卡片 / 海报、分成、提现）、清除做题记录、意见反馈与题目纠错、联系客服、用户协议 / 隐私政策 / 购买须知
- 深浅色和后台配色；小程序首次账号密码登录或短信注册时绑定微信，之后静默登录；激活码、恢复老系统错题、购买入口、AI 解析、底部「背诵」标签页在小程序里由后台「小程序管理」按小程序分别开关

**管理后台**
- 工作台、数据统计（每日趋势、留存、内容热度）
- 内容：模块（免费 / 收费、购买设置和套餐）、题库（科目 / 章节 / 试卷拖动排序）、题目（富文本、Excel 导入导出、批量操作）、组卷规则、背诵资料
- 用户：用户与模块权限、模块用户、激活码、风险告警（防偷题）
- 订单：订单管理、退款申请
- 分销：分销管理、提现审核
- 运营：打卡活动、公告、Banner、反馈处理
- 系统：系统参数（功能开关、主题配色、协议文档）、小程序管理（每个小程序的登录 / 虚拟支付 / 消息推送配置，以及各端显示哪些模块）、发布记录（各端当前线上版本、每次提审和发布）、短信记录、管理员（超级管理员 / 录题员两种角色）
- 侧边栏按上面分组折叠、可收起；切换页面和请求时顶部有进度条，登录后空闲时预加载各页面代码

**运维**
- Docker Compose + Nginx 部署，同一台机器可部署多个品牌；备份脚本、端到端回归脚本
- 重要告警、付款成功、新退款申请、新提现申请和每日汇总推送到飞书
