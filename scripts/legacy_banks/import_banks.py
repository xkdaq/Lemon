"""
把 convert.py 转好的题库导入线上：按 <工作目录>/out/plan.json 里每个题库的模块 / 分类建题库 → 导入题目 → 核对数量。
运行：python3 -I import_banks.py <工作目录>   （会提示输入后台 admin 密码，输入时不显示）
可重复运行：题库已存在且有题目就跳过，不会重复导入。
plan.json 里带 appendTo（线上题库 id）+ appendChapter 的条目只往已有题库追加这个新章节，章节已存在就跳过。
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

modules = {m['name']: m['id'] for m in call('GET', '/modules', token=token)}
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
    category_id = cat_ids[(module_id, b['category'])] if b['category'] else None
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
        if (bank.get('questionCount') or 0) > 0:
            print(f'跳过  {b["name"]}：已存在且有 {bank["questionCount"]} 题')
            continue
    else:
        bank_id = call('POST', '/banks', {'moduleId': module_id, 'categoryId': category_id, 'name': b['name'],
                                          'type': b['type'], 'cover': '', 'intro': '', 'sort': b['sort'], 'status': 1}, token)
        where = b['module'] + (' / ' + b['category'] if b['category'] else '')
        print(f'已新建题库「{b["name"]}」（id={bank_id}，{where}）')
    imported, errors = 0, []
    for f in b['files']:
        r = upload(os.path.join(OUT, f), token, bank_id)
        imported += r['imported']
        errors += [f'第{e["row"]}行 {e["message"]}' for e in r['errors']]
    mark = 'OK  ' if imported == b['rows'] and not errors else 'ERR '
    ok = ok and mark == 'OK  '
    print(f'{mark}{b["name"]}：{imported}/{b["rows"]} 题' + (f'  错误：{errors[:3]}' if errors else ''))

print('全部完成' if ok else '有题库没导完整，请把上面的输出发给 Claude')