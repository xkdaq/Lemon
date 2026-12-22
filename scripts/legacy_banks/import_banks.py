"""
把 convert.py 转好的题库导入线上：按 <工作目录>/out/plan.json 里每个题库的模块 / 分类建题库 → 导入题目 → 核对数量。
运行：python3 -I import_banks.py <工作目录>   （会提示输入后台 admin 密码，输入时不显示）
可重复运行：题库已存在且有题目就跳过，不会重复导入。
plan.json 里带 resumeFiles 的条目：题库已存在时只导这几个文件（上次有文件被整份拒绝、修好后续导）。
plan.json 里带 appendTo（线上题库 id）+ appendChapter 的条目只往已有题库追加这个新章节，章节已存在就跳过。
plan 用到线上没有的模块时，在 out/modules.json 写它的设置（name、sort、free、singleScore、multiScore、status），
脚本先建成下架、全部导完再按设置上架；分类不存在会自动新建。
"""
import getpass, json, os, sys, urllib.request, uuid

BASE = os.environ.get('LEMON_ADMIN_BASE', 'http://106.15.45.85:8091/api/admin')
OUT = os.path.join(sys.argv[1] if len(sys.argv) > 1 else '.', 'out')
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def call(method, path, body=None, token=None, raw=None, ctype='application/json'):
    data = raw if raw is not None else (None if body is None else json.dumps(body).encode())
    headers = {'Content-Type': ctype}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    r = json.loads(opener.open(req, timeout=300).read())
    if r['code'] != 0:
        raise RuntimeError(f'{method} {path}: {r["msg"]}')
    return r['data']


def upload(path, token, bank_id):
    boundary = uuid.uuid4().hex
    content = open(path, 'rb').read()
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{os.path.basename(path)}"\r\n'
            'Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n').encode() \
        + content + f'\r\n--{boundary}--\r\n'.encode()
    return call('POST', f'/questions/import?bankId={bank_id}', token=token, raw=body,
                ctype=f'multipart/form-data; boundary={boundary}')


password = os.environ.get('LEMON_ADMIN_PASSWORD') or getpass.getpass('后台 admin 密码：')
token = call('POST', '/auth/login', {'username': 'admin', 'password': password})['token']
print('登录成功')

online_modules = call('GET', '/modules', token=token)
modules = {m['name']: m['id'] for m in online_modules}
# out/modules.json（可选）：plan 里用到、线上还没有的模块的设置。新模块先建成下架，全部导完再按设置上架；
# 上次没导完、还是下架的也在这次导完后上架
new_modules = {}
modules_file = os.path.join(OUT, 'modules.json')
for m in (json.load(open(modules_file)) if os.path.exists(modules_file) else []):
    if m['name'] not in modules:
        modules[m['name']] = call('POST', '/modules', {**m, 'status': 0}, token)
        new_modules[m['name']] = m
        print(f'已新建模块「{m["name"]}」（id={modules[m["name"]]}，导完前先下架）')
    elif any(o['name'] == m['name'] and o['status'] == 0 for o in online_modules):
        new_modules[m['name']] = m
cat_ids, existing = {}, {}
for mid in modules.values():
    for c in call('GET', f'/categories?moduleId={mid}', token=token):
        cat_ids[(mid, c['name'])] = c['id']
    page = 1
    while True:
        r = call('GET', f'/banks?moduleId={mid}&pageNum={page}&pageSize=200', token=token)
        existing.update({(mid, b['name']): b for b in r['list']})
        if page * 200 >= r['total']:
            break
        page += 1

ok = True
for b in json.load(open(os.path.join(OUT, 'plan.json'))):
    module_id = modules[b['module']]
    have = 0
    if b.get('appendTo'):
        # 老后台给已迁移的题库加了新章节：只把新章节导入线上已有的题库（导入时按章节名匹配，同名章节已存在就跳过）
        bank_id = b['appendTo']
        chapters = call('GET', f'/chapters?bankId={bank_id}', token=token)
        if any(c['name'] == b['appendChapter'] for c in chapters):
            print(f'跳过  {b["name"]}：章节「{b["appendChapter"]}」已存在')
            continue
        print(f'追加章节「{b["appendChapter"]}」到题库「{b["name"]}」（id={bank_id}）')
    elif (module_id, b['name']) in existing:
        bank = existing[(module_id, b['name'])]
        bank_id = bank['id']
        have = bank.get('questionCount') or 0
        if b.get('resumeFiles'):
            # 上次有文件没导进去（整份文件被拒）：修好后只导剩下的文件，已导入的题保留
            print(f'续导  {b["name"]}（id={bank_id}，已有 {have} 题）：{", ".join(b["resumeFiles"])}')
        elif have > 0:
            print(f'跳过  {b["name"]}：已存在且有 {have} 题')
            continue
    else:
        # 分类只在新建题库时用；追加章节不碰分类（后台分类改过名时，按旧名会误建一个空分类）
        if b['category'] and (module_id, b['category']) not in cat_ids:
            cat_ids[(module_id, b['category'])] = call('POST', '/categories', {'moduleId': module_id, 'name': b['category'], 'status': 1}, token)
            print(f'已新建分类「{b["module"]} / {b["category"]}」')
        category_id = cat_ids[(module_id, b['category'])] if b['category'] else None
        bank_id = call('POST', '/banks', {'moduleId': module_id, 'categoryId': category_id, 'name': b['name'],
                                          'type': b['type'], 'cover': '', 'intro': '', 'sort': b['sort'], 'status': 1}, token)
        where = b['module'] + (' / ' + b['category'] if b['category'] else '')
        print(f'已新建题库「{b["name"]}」（id={bank_id}，{where}）')
    imported, errors = (have if b.get('resumeFiles') else 0), []
    for f in b.get('resumeFiles') or b['files']:
        r = upload(os.path.join(OUT, f), token, bank_id)
        imported += r['imported']
        errors += [f'第{e["row"]}行 {e["message"]}' for e in r['errors']]
    mark = 'OK  ' if imported == b['rows'] and not errors else 'ERR '
    ok = ok and mark == 'OK  '
    print(f'{mark}{b["name"]}：{imported}/{b["rows"]} 题' + (f'  错误：{errors[:3]}' if errors else ''))

for name, m in new_modules.items():
    if ok:
        call('PUT', f'/modules/{modules[name]}', m, token)
        print(f'模块「{name}」已按设置' + ('上架' if m.get('status', 1) == 1 else '保存（下架）'))
    else:
        print(f'模块「{name}」还是下架，导完整后再运行一次就会上架')

print('全部完成' if ok else '有题库没导完整，请把上面的输出发给 Claude')