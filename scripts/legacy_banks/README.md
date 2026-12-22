# 老系统（迅课）题库同步到新系统

1. 起本机接收器（只监听 127.0.0.1:18765）：`python3 -I receiver.py <工作目录>/raw`
2. 在浏览器里登录老后台题库页，执行 JS：调老后台的 `/api/v1/q_bank/list`、`/api/category?type=qBank`、`/api/chapter?qBankId=`、`/api/question?qBankId=`，
   把要迁移的题库推到接收器：`meta.json`（`categories`、`banks`、`selected` 题库 id 列表）和每个题库一个 `bank_<id>.json`（`bank`、`chapters`、`questions`）
3. 转换：`python3 -I convert.py <工作目录>`，生成 `out/plan.json` 和导入用的 Excel；按需改 plan.json 里每个题库的 `module` / `category` / `sort`。
   老题库新加了章节时，只保留新章节的行另存一个 Excel，plan 条目加 `appendTo`（线上题库 id）和 `appendChapter`（章节名）
4. 导入线上：`python3 -I import_banks.py <工作目录>`，输入后台 admin 密码；可重复运行，已导入的会跳过
5. 用 `/api/app/banks/<id>` 和 `/api/app/banks/<id>/chapters` 核对题数和章节

## 刷刷导出的 Excel（ExcelHuaji/out/刷刷/<编号>/*.xlsx）

不走上面的 1–3 步：写一个 spec.json（题库名、模块、分类、排序、类型、科目顺序，格式见脚本开头说明），
`python3 -I convert_shuashua.py <刷刷目录> <工作目录> spec.json` 生成 `out/plan.json` 和导入 Excel，再按第 4、5 步导入、核对。
