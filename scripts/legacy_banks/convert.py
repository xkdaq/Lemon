"""
迅课题库导出 JSON → Lemon 导入 Excel。
- 分类：考研政治取二级分类（xx专区），考研教育学取三级分类（333真题、27版333…）
- 题库类型：一级章节像试卷（卷/套/模拟/真题…）→ 试卷型（章节=套卷，二级=小节）；否则科目型，单一科目（章节=一级，小节=二级）
- 材料题：材料内容以引用块拼到每道小题题干前（不生成“材料”行），客观小题也能带上材料
- 每个文件不超过 1900 行，按章节边界切分
用法：python3 -I convert.py <工作目录>   读 <工作目录>/raw，输出 <工作目录>/out/plan.json（题库清单）+ out/<bankId>_<n>.xlsx
之后按需修改 plan.json 里每个题库的 module / category / sort，再用 import_banks.py 导入
"""
import json, glob, os, re, html, sys
from openpyxl import Workbook

WORK = sys.argv[1] if len(sys.argv) > 1 else '.'
RAW, OUT = os.path.join(WORK, 'raw'), os.path.join(WORK, 'out')
os.makedirs(OUT, exist_ok=True)
MAX_ROWS = 1900
HEADER = ['科目', '章节', '小节', '题型', '题干'] + [f'选项{c}' for c in 'ABCDEFGH'] + ['答案', '解析', '分值', '难度', '来源']
TYPE = {'1': '单选题', '2': '多选题', '3': '判断题'}  # 其余都是主观题
DIFF = {1: '简单', 2: '中等', 3: '困难'}
PAPER_RE = re.compile(r'肖[四八]|卷|套|模拟|模考|测试|真题|作业|押题|预测|^\d{4}年$')
LEAD_NO = re.compile(r'^(\s*(?:<[^>]+>\s*)*)\d{1,3}\s*[.．、]\s*')

meta = json.load(open(f'{RAW}/meta.json'))
# 老后台已删掉、但题库上还挂着的分类
DELETED_CATS = {4286: {'id': 4286, 'path': ['教师招聘', '教招刷题'], 'order': 0}}
cats = {**DELETED_CATS, **{c['id']: c for c in meta['categories']}}


def category_of(bank):
    for cid in bank.get('categoryIds') or []:
        p = cats.get(cid, {}).get('path') or []
        if p and p[0] == '考研政治' and len(p) >= 2:
            return '政治', p[1], cats[cid]
        if p and p[0] == '考研教育学' and len(p) >= 3:
            return '教育学', p[2], cats[cid]
        if p and p[0] == '考研教育专二':
            return '专业二', None, cats[cid]
        if p and p[0] == '教师招聘' and len(p) >= 2:
            return '教招', p[1], cats[cid]
    return None, None, None


def clean_cell(s):
    s = (s or '').strip()
    # Excel 单元格上限 32767 字符
    return s[:32000]


def text_of(h):
    return html.unescape(re.sub(r'<[^>]+>', '', h or '')).strip()


def answer_letters(ans):
    if not isinstance(ans, list):
        return ''
    try:
        return ''.join(chr(65 + int(i)) for i in sorted(int(x) for x in ans))
    except (TypeError, ValueError):
        return ''


def reference_html(q):
    """主观题参考答案：问答题 answer 是 HTML 列表；填空题是二维列表"""
    a = q.get('answer')
    if q['type'] == '7' and isinstance(a, list):
        parts = ['、'.join(text_of(x) for x in (blank if isinstance(blank, list) else [blank])) for blank in a]
        parts = [p for p in parts if p]
        return '<p>参考答案：' + '；'.join(html.escape(p) for p in parts) + '</p>' if parts else ''
    if isinstance(a, list):
        return ''.join(x for x in a if isinstance(x, str))
    return a if isinstance(a, str) else ''


def walk(nodes, path, out_paths, order):
    for n in nodes:
        p = path + [n]
        out_paths[n['id']] = p
        order.append(n['id'])
        walk(n.get('children') or [], p, out_paths, order)


plan = []
stats = {'banks': 0, 'rows': 0, 'skipped': []}
for bank_order, bid in enumerate(meta['selected']):
    f = f'{RAW}/bank_{bid}.json'
    if not os.path.exists(f):
        stats['skipped'].append((bid, '未导出'))
        continue
    d = json.load(open(f))
    b = d['bank']
    module, category, cat = category_of(b)
    paths, order = {}, []
    walk(d['chapters'] or [], [], paths, order)
    qs = d['questions']
    by_chapter, subs = {}, {}
    # 不在任何章节下的题（老后台显示为“无章节”）用户在老系统里看不到，多是录了一半的废题，不迁移
    chapter_ids = {str(k) for k in paths}
    orphans = [q['id'] for q in qs if not q.get('parentId') and str(q['chapterId']) not in chapter_ids]
    if orphans:
        stats['skipped'].append((bid, f'无章节的题 {orphans}'))
        qs = [q for q in qs if q['id'] not in orphans]
    for q in qs:
        if not q.get('parentId') and str(q['chapterId']) not in chapter_ids:
            continue
        if q.get('parentId'):
            subs.setdefault(q['parentId'], []).append(q)
        else:
            by_chapter.setdefault(q['chapterId'], []).append(q)
    key = lambda q: (q.get('seq') or 0, q['id'])

    def names(cid):
        p = [n for n in paths.get(cid, []) if n.get('type') != 'classify']
        return [n['title'].strip() for n in p]

    l1 = [names(cid)[0] for cid in by_chapter if names(cid)]
    paper = bool(l1) and sum(bool(PAPER_RE.search(x)) for x in l1) >= len(l1) * 0.6 \
        and any(q['type'] in ('1', '2', '3') for q in qs)
    course_name = re.sub(r'^【[^】]*】', '', b['title']).strip()[:64] or b['title'][:64]

    # 老后台按“分组”（classify）分成多个科目的题库：科目取分组名
    # 分组节点与章节是平级的：分组后面紧跟的一级章节都属于它
    top_group, cur_group = {}, None
    for n in d['chapters'] or []:
        if n.get('type') == 'classify':
            cur_group = n['title'].strip()[:64]
        else:
            top_group[str(n['id'])] = cur_group

    def group_of(cid):
        p = paths.get(cid) or paths.get(str(cid)) or []
        return top_group.get(str(p[0]['id'])) if p else None
    groups = {group_of(cid) for cid in by_chapter if group_of(cid)}
    multi_course = not paper and len(groups) >= 2

    rows = []  # (chapterKey, row)
    def emit(q, chap_names, material=None, q_group=None):
        t = TYPE.get(q['type'], '主观题')
        stem = q.get('stem') or ''
        if material:
            stem = f'<blockquote>{material}</blockquote>{stem}'
        opts = q.get('options') if isinstance(q.get('options'), list) else []
        opt_text = [text_of(o) if isinstance(o, str) else '' for o in opts][:8]
        if t == '主观题':
            ans, opt_text = reference_html(q), []
        else:
            ans = answer_letters(q.get('answer'))
        chapter = chap_names[0] if chap_names else '未分章'
        section = ' · '.join(chap_names[1:])[:32] if len(chap_names) > 1 else ''
        course = '' if paper else (q_group or course_name)
        row = [course, chapter[:128], section, t, clean_cell(stem)] + \
              [clean_cell(x) for x in opt_text] + [''] * (8 - len(opt_text)) + \
              [clean_cell(ans), clean_cell(q.get('analysis')), q.get('score') or '', DIFF.get(q.get('difficulty'), ''),
               (str(q['year']) + '年') if q.get('year') else (q.get('source') or '')[:64]]
        rows.append((chapter, row))

    for cid in order + [c for c in by_chapter if c not in paths]:
        for q in sorted(by_chapter.get(cid, []), key=key):
            cn = names(cid)
            # 题型是材料题但没有小题、有解析：材料和问题都写在题干里的案例分析题，按普通主观题导入
            standalone = q['type'] == '6' and not q.get('subCount') and q['id'] not in subs \
                and (text_of(q.get('analysis')) or reference_html(q))
            if (q['type'] == '6' or q.get('subCount')) and not standalone:
                material = LEAD_NO.sub(r'\1', q.get('stem') or '')
                kids = sorted(subs.pop(q['id'], []), key=key)
                if not kids:
                    stats['skipped'].append((bid, f'材料题 {q["id"]} 没有小题'))
                for s in kids:
                    emit(s, cn, material, group_of(cid) if multi_course else None)
            else:
                emit(q, cn, None, group_of(cid) if multi_course else None)
    for pid, kids in subs.items():  # 父题不在本题库的小题：单独导入
        for s in sorted(kids, key=key):
            emit(s, names(s['chapterId']), None, group_of(s['chapterId']) if multi_course else None)

    # 按章节边界切分文件，每个文件不超过 MAX_ROWS 行（后台一次最多导入 2000 题）；
    # 单个章节超过 MAX_ROWS 时才拆开，导入时同名章节会接着往里加
    groups = []  # 连续的同一 科目 + 章节
    for _, row in rows:
        key = (row[0], row[1])
        if groups and groups[-1][0] == key:
            groups[-1][1].append(row)
        else:
            groups.append((key, [row]))
    files, cur = [], []
    for _, g in groups:
        for i in range(0, len(g), MAX_ROWS):
            part = g[i:i + MAX_ROWS]
            if cur and len(cur) + len(part) > MAX_ROWS:
                files.append(cur); cur = []
            cur += part
    if cur:
        files.append(cur)
    names_out = []
    for i, frows in enumerate(files, 1):
        wb = Workbook(); ws = wb.active; ws.append(HEADER)
        for r in frows:
            ws.append(r)
        fn = f'{bid}_{i}.xlsx'; wb.save(f'{OUT}/{fn}'); names_out.append(fn)
    plan.append({'oldId': bid, 'name': b['title'][:64], 'module': module, 'category': category,
                 'categoryOrder': cat['order'] if cat else 0, 'type': 2 if paper else 1,
                 'sort': bank_order, 'rows': len(rows), 'files': names_out, 'oldCount': len(qs)})
    stats['banks'] += 1; stats['rows'] += len(rows)

json.dump(plan, open(f'{OUT}/plan.json', 'w'), ensure_ascii=False, indent=1)
print(json.dumps(stats, ensure_ascii=False))