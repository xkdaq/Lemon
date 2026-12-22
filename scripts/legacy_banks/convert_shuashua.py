"""
「刷刷」导出的题库 Excel（列：ID、题目、题型、分数、难度、选项A~E、答案、解析、科目、一级目录、二级目录）→ Lemon 导入 Excel + plan.json，
之后用 import_banks.py 导入线上。

用法：python3 -I convert_shuashua.py <刷刷目录> <工作目录> <spec.json>
spec.json 是题库清单，每项：
  {"dir": "62", "name": "【27版】CG教基题海（安徽）", "module": "教招", "category": "教招刷题", "sort": 3,
   "type": 1,                                  # 1 科目型（科目=科目列、章节=一级目录、小节=二级目录）；2 试卷型（章节=二级目录即套卷名、小节=题型）
   "courses": ["教育学", "心理学", ...],        # 科目顺序（= 文件名去掉 .xlsx），决定新系统里科目的排序
   "renameChapter": {"旧一级目录": "新名字"},   # 可选：修正源文件里写错的章名
   "renameSection": {"旧二级目录": "新名字"},   # 可选：小节最长 32 字，超长的在这里改短
   "answers": {"题目ID": "C"}}                  # 可选：源文件缺答案、解析里也找不到时手工补
输出：<工作目录>/out/plan.json 和 out/<dir>_<n>.xlsx（每个文件不超过 1900 题，按章节边界切分）

处理规则：
- 题干开头的题号（“12.”）去掉：源文件按小节、题型分别从 1 编号，后台导入时自动去题号认不出来
- 单选题选项只有“正确 / 错误”的是判断题，转成判断题（答案 对 / 错）
- 问答题按主观题导入，参考答案在解析里；解析开头重复了题干的去掉
- 单选 / 判断缺答案时，从解析里的“故本题选X / 说法错误”补；补出多个字母的单选题改成多选题
- 二级目录是“不分小节”的留空，用户端按题型分组
"""
import json, os, re, sys
from collections import Counter
from openpyxl import Workbook, load_workbook

SRC, WORK, SPEC = sys.argv[1], sys.argv[2], sys.argv[3]
OUT = os.path.join(WORK, 'out')
os.makedirs(OUT, exist_ok=True)
MAX_ROWS = 1900
HEADER = ['科目', '章节', '小节', '题型', '题干'] + [f'选项{c}' for c in 'ABCDE'] + ['答案', '解析', '分值', '难度', '来源']
LEAD_NO = re.compile(r'^\s*\d{1,3}\s*[.．、]\s*')
TF_OPTIONS = {('正确', '错误'): 'AB', ('错误', '正确'): 'BA', ('对', '错'): 'AB', ('√', '×'): 'AB'}
PICK = re.compile(r'(?:故|因此|所以)?本题(?:正确)?(?:答案)?(?:应)?选\s*[：:]?\s*([A-E]{1,5})')
TF_WRONG = re.compile(r'(?:说法|表述|观点|题干)(?:是)?错误|故本题错误|本题(?:的)?说法不正确')
TF_RIGHT = re.compile(r'(?:说法|表述|观点|题干)(?:是)?正确|故本题正确')


def cell(v):
    return '' if v is None else str(v).strip()


def read_rows(path):
    ws = load_workbook(path, read_only=True).worksheets[0]
    rows = list(ws.iter_rows(values_only=True))
    head = [cell(h) for h in rows[0]]
    need = ['ID', '题目', '题型', '分数', '难度', '选项A', '选项B', '选项C', '选项D', '选项E', '答案', '解析', '科目', '一级目录', '二级目录']
    missing = [h for h in need if h not in head]
    if missing:
        sys.exit(f'{path} 缺少列：{missing}')
    idx = {h: head.index(h) for h in need}
    return [{h: cell(r[idx[h]]) if idx[h] < len(r) else '' for h in need}
            for r in rows[1:] if any(c not in (None, '') for c in r)]


notes = []
plan = []
for spec in json.load(open(SPEC)):
    d = spec['dir']
    files = sorted(f[:-5] for f in os.listdir(os.path.join(SRC, d)) if f.endswith('.xlsx') and not f.startswith('~$'))
    courses = spec.get('courses') or files
    if sorted(courses) != files:
        sys.exit(f'{d}：courses {courses} 和目录里的文件 {files} 对不上')
    paper = spec.get('type', 1) == 2
    out_rows = []
    for course in courses:
        for q in read_rows(os.path.join(SRC, d, course + '.xlsx')):
            qid = q['ID']
            stem = LEAD_NO.sub('', q['题目'], count=1).strip()
            opts = [q['选项' + k] for k in 'ABCDE']
            filled = tuple(o for o in opts if o)
            answer, analysis = q['答案'].replace(' ', '').upper(), q['解析']
            t = q['题型']
            if t == '问答题':
                t = '主观'
                if analysis.startswith(stem) and len(analysis) > len(stem):
                    analysis = analysis[len(stem):].lstrip('\n ：:')
            elif t == '单选题' and filled in TF_OPTIONS and all(o == '' for o in opts[len(filled):]):
                t = '判断'
                if not answer:
                    answer = 'B' if TF_WRONG.search(analysis) else 'A' if TF_RIGHT.search(analysis) else ''
                    if answer:
                        answer = TF_OPTIONS[filled][0 if answer == 'A' else 1]  # 按选项文字换算
                        notes.append(f'{d} {qid} 判断题缺答案，按解析补为 {"对" if answer == TF_OPTIONS[filled][0] else "错"}')
                if answer:
                    answer = '对' if filled[ord(answer) - 65] in ('正确', '对', '√') else '错'
                opts = [''] * 5
            elif t in ('单选题', '多选题'):
                t = t[:2]
                if not answer:
                    m = PICK.search(analysis)
                    if m:
                        answer = m.group(1)
                        if t == '单选' and len(answer) > 1:
                            t = '多选'
                        notes.append(f'{d} {qid} {t}题缺答案，按解析补为 {answer}')
            else:
                sys.exit(f'{d} {qid} 未知题型 {t}')
            if qid in spec.get('answers', {}):
                answer = spec['answers'][qid]
                notes.append(f'{d} {qid} 答案按 spec 设为 {answer}')
            if t != '主观' and not answer:
                sys.exit(f'{d} {qid} 缺答案，解析里也找不到，请在 spec 的 answers 里补')
            chapter = spec.get('renameChapter', {}).get(q['一级目录'], q['一级目录'])
            section = spec.get('renameSection', {}).get(q['二级目录'], q['二级目录'])
            if section == '不分小节':  # 刷刷的占位词：留空，用户端按题型（单选题 / 多选题…）分组
                section = ''
            if paper:
                chapter, section = section, {'单选': '单选题', '多选': '多选题', '判断': '判断题', '主观': '问答题'}[t]
            if len(section) > 32 or len(chapter) > 128:
                sys.exit(f'{d} 名称太长（小节 ≤32、章节 ≤128 字），请在 spec 里改短：{section if len(section) > 32 else chapter}')
            out_rows.append([course, chapter, section, t, stem] + opts + [answer if t != '主观' else '', analysis,
                                                                         q['分数'], q['难度'], ''])
    # 按 科目+章节 连续分组切文件，单个文件不超过 MAX_ROWS
    groups = []
    for r in out_rows:
        key = (r[0], r[1])
        if groups and groups[-1][0] == key:
            groups[-1][1].append(r)
        else:
            groups.append((key, [r]))
    chunks, cur = [], []
    for _, g in groups:
        for i in range(0, len(g), MAX_ROWS):
            part = g[i:i + MAX_ROWS]
            if cur and len(cur) + len(part) > MAX_ROWS:
                chunks.append(cur)
                cur = []
            cur += part
    if cur:
        chunks.append(cur)
    names = []
    for i, chunk in enumerate(chunks, 1):
        wb = Workbook()
        ws = wb.active
        ws.append(HEADER)
        for r in chunk:
            ws.append(r)
        fn = f'{d}_{i}.xlsx'
        wb.save(os.path.join(OUT, fn))
        names.append(fn)
    types = Counter(r[3] for r in out_rows)
    plan.append({'oldId': d, 'name': spec['name'], 'module': spec['module'], 'category': spec['category'],
                 'type': 2 if paper else 1, 'sort': spec['sort'], 'rows': len(out_rows), 'files': names})
    print(f'{d} {spec["name"]}：{len(out_rows)} 题 {dict(types)}，'
          f'{len({(r[0], r[1]) for r in out_rows})} 个章节，{len(names)} 个文件')

json.dump(plan, open(os.path.join(OUT, 'plan.json'), 'w'), ensure_ascii=False, indent=1)
for n in notes:
    print('  补答案：' + n)
