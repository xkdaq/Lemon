"""
「刷刷」导出的题库 Excel（列：ID、题目、题型、分数、难度、选项A~E、答案、解析、科目、一级目录、二级目录）→ Lemon 导入 Excel + plan.json，
之后用 import_banks.py 导入线上。

用法：python3 -I convert_shuashua.py <刷刷目录> <工作目录> <spec.json>
spec.json 是题库清单，每项：
  {"dir": "62", "name": "【27版】CG教基题海（安徽）", "module": "教招", "category": "教招刷题", "sort": 3,
   "type": 1,                                  # 1 科目型（科目=科目列、章节=一级目录、小节=二级目录）；2 试卷型（章节=二级目录即套卷名、小节=题型）
   "courseFrom": "一级目录",                    # 可选，科目型：科目=一级目录、章节=二级目录、小节=题型（时政这类“年份 / 月份”结构）
   "renameCourse": {"2026年 教育时政": "26年教育时政"},  # 可选：科目改名（courseFrom 时是一级目录，否则是文件名）
   "chapterFrom": "二级目录",                   # 可选，科目型：科目=文件名、章节=二级目录、小节=题型（一级目录只有一个占位名时用）
   "chapterMap": {"一级目录/二级目录": "章节名", "一级目录/*": "章节名"},  # 可选：按两级目录直接指定章节名（目录层级错位时用）
   "chapterOrder": ["章节名", ...],              # 可选：章节按这个顺序排（没列出的排在后面，保持原顺序）
   "dedupe": true,                              # 可选：同一章里题干、选项、答案完全相同的题只留一道
   "courses": ["教育学", "心理学", ...],        # 科目顺序（= 文件名去掉 .xlsx），决定新系统里科目的排序
   "renameChapter": {"旧章名": "新名字"},       # 可选：修正源文件里写错的章名
   "renameSection": {"旧二级目录": "新名字"},   # 可选：小节最长 32 字，超长的在这里改短
   "answers": {"题目ID": "C"},                  # 可选：源文件缺答案、解析里也找不到时手工补
   "include": {"26年教育时政": ["6月 教育时政"]},  # 可选：只要这些 科目 → 章节（改名后的名字）
   "material": ["资料分析/*", "言语/第四章 篇章阅读"],  # 可选：这些 科目/章节 有共用材料（* 表示整个科目）
   "passages": {"言语理解与表达/第四章 篇章阅读": "第[一二三四五六七八九十]+篇"},  # 可选：文章错位时按这个标记挪回
   "skip": ["117417"],                          # 可选：不导入的题 ID
   "replace": {"216009": [["原文", "改成"]]},  # 可选：按题 ID 修题干原文
   "options": {"215944": ["选项A", "选项B", "选项C", "选项D"]},  # 可选：按题 ID 补选项
   "imageMap": "/path/map.json",                # 可选：图片原地址 → /uploads/... 的映射（服务器上下载图片后生成）
   "appendTo": 157}                             # 可选：往线上已有题库追加章节，每章一个文件；线上已有同名章节的导入时跳过
输出：<工作目录>/out/plan.json 和 out/<dir>_<n>.xlsx（每个文件不超过 1900 题，按章节边界切分）

处理规则：
- 题干开头的题号（“12.”）去掉：源文件按小节、题型分别从 1 编号，后台导入时自动去题号认不出来
- 单选题选项只有“正确 / 错误”的是判断题，转成判断题（答案 对 / 错）
- 问答题按主观题导入，参考答案在解析里；解析开头重复了题干的去掉
- 单选 / 判断缺答案时，从解析里的“故本题选X / 说法错误”补；补出多个字母的单选题改成多选题
- 二级目录是“不分小节”的留空，用户端按题型分组
- 共用材料（spec material 列出的 科目/章节）：同一小节里相邻几题题干开头相同的部分当作材料，
  输出成 <blockquote>材料</blockquote>小题题干，用户端练习页把材料放进可拖动高度的框里
- 篇章阅读文章错位（spec passages）：刷刷把第 N 篇文章接在第 N-1 篇最后一题题干末尾，第一篇没有；
  按「第X篇」把文章挪给后面几题，没有文章的题跳过
- 图片：题干、解析里的 <img> 按 spec imageMap（原地址 → /uploads/...）换成自家服务器地址，带图的题干 / 解析转成 HTML；
  有没映射的图片时不写 plan.json，把要下载的地址写进 out/images.txt
- spec skip 里的题 ID 不导入（如答案、解析都空的题）；spec replace 按题 ID 修题干原文（如源数据漏了材料图）；
  spec options 按题 ID 补选项（选项画在图里、源数据为空时）
- LaTeX 公式（$...$、$$...$$、跨行公式、括号里的 \\frac 等）转成普通文字：分数 a/b、上下标 x² a₁、\\times ×、\\sqrt √、
  希腊字母、° ′ 等（用户端 rich-text 不能渲染公式）；配不上对的 $ 去掉
- 自查：单选 / 多选少于 2 个选项、答案字母不在选项里时报错退出（刷刷 Excel 只有选项 A~E，原题超过 5 个选项的会丢，要 skip）
"""
import html as htmlmod, json, os, re, sys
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


# ==================== LaTeX 公式 → 普通文字（用户端 rich-text 不能渲染公式） ====================
TEX_SPAN = re.compile(r'\$\$(.{1,400}?)\$\$|\$([^$\n]{1,400}?)\$', re.S)
TEX_SYMBOLS = {
    '%': '%', 'times': '×', 'div': '÷', 'approx': '≈', 'pi': 'π', 'triangle': '△', 'cdots': '…', 'dots': '…',
    'ldots': '…', 'cap': '∩', 'cup': '∪', 'angle': '∠', 'sim': '~', 'backsim': '∽', 'leqslant': '≤', 'leq': '≤',
    'le': '≤', 'geqslant': '≥', 'geq': '≥', 'ge': '≥', 'neq': '≠', 'ne': '≠', 'cdot': '·', 'perp': '⊥', 'to': '→',
    'rightarrow': '→', 'longrightarrow': '→', 'Rightarrow': '⇒', 'leftarrow': '←', 'alpha': 'α', 'beta': 'β',
    'theta': 'θ', 'Delta': 'Δ', 'delta': 'δ', 'gamma': 'γ', 'Gamma': 'Γ', 'lambda': 'λ', 'mu': 'μ', 'rho': 'ρ',
    'sigma': 'σ', 'Sigma': 'Σ', 'omega': 'ω', 'Omega': 'Ω', 'phi': 'φ', 'varphi': 'φ', 'epsilon': 'ε', 'eta': 'η',
    'tau': 'τ', 'nu': 'ν', 'xi': 'ξ', 'zeta': 'ζ', 'kappa': 'κ', 'psi': 'ψ', 'chi': 'χ', 'prime': '′', 'pm': '±', 'mp': '∓', 'star': '★', 'uparrow': '↑', 'downarrow': '↓',
    'oplus': '⊕', 'odot': '⊙', 'parallel': '∥', 'cong': '≅', 'frown': '⌒', 'circ': '○', 'infty': '∞',
    'because': '∵', 'therefore': '∴', 'in': '∈', 'square': '□', 'bigcirc': '○', 'lt': '<', 'gt': '>',
    '{': '{', '}': '}', '&': '&', '#': '#', '$': '$', '_': '_', ' ': ' ', ',': ' ', ';': ' ', ':': ' ', '!': '',
    'quad': ' ', 'qquad': '  ', 'space': ' ', '\\': '\n',
}
TEX_DROP = {'displaystyle', 'left', 'right', 'rm', 'bf', 'it', 'limits', 'nolimits', 'big', 'Big', 'bigg', 'Bigg'}
SUP = str.maketrans('0123456789+-=()n', '⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿ')
SUB = str.maketrans('0123456789+-=()', '₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎')
CIRCLED = '①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳'


def _group(s, i):
    """读一个参数：{...} 整组或单个字符 / 命令，返回 (原文, 下一位置)"""
    while i < len(s) and s[i] == ' ':
        i += 1
    if i >= len(s):
        return '', i
    if s[i] == '{':
        depth, j = 0, i
        while j < len(s):
            depth += {'{': 1, '}': -1}.get(s[j], 0)
            if depth == 0:
                return s[i + 1:j], j + 1
            j += 1
        return s[i + 1:], len(s)
    if s[i] == '\\':
        m = re.match(r'\\([a-zA-Z]+|.)', s[i:])
        return m.group(0), i + len(m.group(0))
    return s[i], i + 1


def _wrap(t):
    """分子 / 分母 / 根号里不止一个数或字母时加括号"""
    return t if re.fullmatch(r'[0-9A-Za-z.%π△∠\u4e00-\u9fff]+|\(.*\)', t) else f'({t})'


def _tex(s):
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == '\\':
            m = re.match(r'\\([a-zA-Z]+|.)', s[i:])
            name, i = m.group(1), i + len(m.group(0))
            if name in ('frac', 'dfrac', 'tfrac', 'cfrac'):
                a, i = _group(s, i)
                b, i = _group(s, i)
                out.append(f'{_wrap(_tex(a))}/{_wrap(_tex(b))}')
            elif name == 'sqrt':
                n = ''
                if i < len(s) and s[i] == '[':
                    j = s.index(']', i)
                    n, i = s[i + 1:j], j + 1
                a, i = _group(s, i)
                out.append(_tex(n).translate(SUP) + '√' + _wrap(_tex(a)))
            elif name in ('text', 'mathrm', 'textrm', 'mathbf', 'boldsymbol', 'textbf', 'mathit', 'operatorname',
                          'overline', 'underline', 'widehat', 'hat', 'vec', 'mbox'):
                a, i = _group(s, i)
                out.append(_tex(a))
            elif name == 'textcircled':
                a, i = _group(s, i)
                a = _tex(a)
                out.append(CIRCLED[int(a) - 1] if a.isdigit() and 1 <= int(a) <= 20 else f'({a})')
            elif name in ('overset', 'stackrel'):
                top, i = _group(s, i)
                base, i = _group(s, i)
                out.append(_tex(base) if _tex(base) not in ('=', '→') else f'{_tex(base)}({_tex(top)}){_tex(base)}')
            elif name == 'xlongequal':
                a, i = _group(s, i)
                out.append(f'=({_tex(a)})=')
            elif name in ('underbrace', 'overbrace'):
                a, i = _group(s, i)
                out.append(_tex(a))
            elif name in ('begin', 'end'):
                _, i = _group(s, i)
                if i < len(s) and s[i] == '{':  # \begin{array}{cc}
                    _, i = _group(s, i)
            elif name in TEX_DROP:
                pass
            elif name in TEX_SYMBOLS:
                out.append(TEX_SYMBOLS[name])
            else:
                out.append(name)
        elif c in '^_':
            a, i = _group(s, i + 1)
            if c == '^' and a.strip() in ('\\circ', 'circ', '°'):
                out.append('°')
                continue
            t = _tex(a)
            if c == '^' and t in ('′', '″', '*', '+', '-', '⁺'):  # 角分、上标正负号等直接接在后面
                out.append('⁺' if t == '+' else t)
                continue
            table = SUP if c == '^' else SUB
            out.append(t.translate(table) if all(ch in '0123456789+-=()' + ('n' if c == '^' else '') for ch in t)
                       else (f'^({t})' if c == '^' else t))
        elif c in '{}':
            i += 1
        elif c == ' ':  # 公式里的空格只是排版，TeX 本身也忽略（要空格用 \\quad）
            i += 1
        elif c == '&':
            out.append(' ')
            i += 1
        elif c == '~':
            out.append(' ')
            i += 1
        else:
            out.append(c)
            i += 1
    return ''.join(out)


# 跨行的公式（多行推导）：中间有 TeX 命令、不夹图片才当公式，免得把两个不相干的 $ 配成一对
TEX_MULTILINE = re.compile(r'\$((?:(?!<img)[^$]){0,800}?\\[a-zA-Z](?:(?!<img)[^$]){0,800}?)\$', re.S)


# ==================== 富文本节点 JSON → 普通文字 ====================
# 个别格子导出的不是文字，而是对方 App 的 rich-text 节点数组（KaTeX 公式渲染后的 span 树），
# 形如 [{"type":"node","name":"span","children":[{"type":"text","text":"…"}]}, {"name":"span","attrs":{"class":"katex …"}…}]。
# 原样导入会在用户端显示成一大串 JSON，这里按 KaTeX 的结构还原成文字（分数写成 1/11）。

def _ncls(n):
    return ((n.get('attrs') or {}).get('class') or '').split()


def _nwalk(n):
    yield n
    for k in n.get('children') or []:
        yield from _nwalk(k)


def _nfind(n, name):
    return next((x for x in _nwalk(n) if name in _ncls(x)), {})


def _ntop(n):
    """vlist 子节点的 style top（em），分辨上标 / 下标"""
    m = re.search(r'top:\s*(-?[\d.]+)em', (n.get('attrs') or {}).get('style') or '')
    return float(m.group(1)) if m else 0.0


def _vlist_parts(n, skip=()):
    """KaTeX vlist 里从下往上排的几层，去掉分数线这类空层，返回 [(top, 文字)]"""
    parts = []
    for k in _nfind(n, 'vlist').get('children') or []:
        if any(c in skip for x in _nwalk(k) for c in _ncls(x)):
            continue
        t = _ntext(k)
        if t:
            parts.append((_ntop(k), t))
    return parts


def _ntext(n):
    if n.get('type') == 'text':
        return (n.get('text') or '').replace('\u200b', '')
    c = _ncls(n)
    if 'katex-mathml' in c:
        return ''
    if 'mfrac' in c:
        parts = _vlist_parts(n, skip=('frac-line',))
        if len(parts) == 2:  # 下面是分母、上面是分子
            return f'{_wrap(parts[1][1])}/{_wrap(parts[0][1])}'
    if 'sqrt' in c:
        parts = _vlist_parts(n, skip=('hide-tail',))
        if parts:
            return '√' + _wrap(parts[0][1])
    if 'msupsub' in c:
        out = ''
        for top, t in _vlist_parts(n):
            sup = top < -2.8  # 上标比下标抬得高
            conv = t.translate(SUP if sup else SUB)
            out += conv if conv != t or not t else ('^' if sup else '_') + _wrap(t)
        return out
    return ''.join(_ntext(k) for k in n.get('children') or [])


def nodes_to_text(s):
    if not s or not s.lstrip().startswith('[{') or '"children"' not in s:
        return s
    try:
        nodes = json.loads(s)
    except ValueError:
        return s
    if not isinstance(nodes, list) or not all(isinstance(n, dict) for n in nodes):
        return s
    return ''.join(_ntext(n) for n in nodes).strip()


def tex_to_text(s):
    s = nodes_to_text(s)
    if not s or ('$' not in s and not re.search(r'\\[a-zA-Z]', s)):
        return s
    conv = lambda m: re.sub(r' {2,}', ' ', _tex(next(g for g in m.groups() if g is not None))).strip()
    s = TEX_SPAN.sub(conv, s)
    s = TEX_MULTILINE.sub(conv, s)
    s = re.sub(r'\$\$', '', s)  # 空的 $$（源数据里多出来的）
    s = '\n'.join(_orphan_line(line) for line in s.split('\n'))
    # \( ... \) 写法的行内公式，导出后只剩半角括号：去掉括号转文字；全角括号是正文里的，保留
    s = re.sub(r'\(([^()\n]*\\[a-zA-Z][^()\n]*)\)', lambda m: _tex(m.group(1)), s)
    return re.sub(r'（([^（）\n]*\\[a-zA-Z][^（）\n]*)）', lambda m: '（' + _tex(m.group(1)) + '）', s)


def _orphan_line(line):
    """配不上对的 $（源数据导出时公式里的 < 被当成标签删了）：这一行有公式命令就整行按公式转，否则只删 $"""
    if '$' not in line:
        return line
    parts = re.split(r'(<img\b[^>]*>)', line)
    for k in range(0, len(parts), 2):
        seg = parts[k]
        if re.search(r'\\[a-zA-Z]', seg):
            seg = re.sub(r' {2,}', ' ', _tex(seg.replace('$', '')))
        parts[k] = seg.replace('$', '')
    return ''.join(parts)


IMG_TAG = re.compile(r'<img\b[^>]*>', re.I)
IMG_SRC = re.compile(r'''\bsrc\s*=\s*(["'])(.*?)\1''', re.I | re.S)
MISSING_IMAGES = []  # 没在 imageMap 里的图片地址（按出现顺序去重）


def local_src(tag, url_map):
    m = IMG_SRC.search(tag)
    url = htmlmod.unescape(m.group(2)).strip() if m else ''
    if url.startswith('/uploads/'):
        return url
    if url in url_map:
        return url_map[url]
    if url and url not in MISSING_IMAGES:
        MISSING_IMAGES.append(url)
    return url


def to_html(text, url_map):
    """纯文本（可夹 <img>）→ HTML：每行一段，图片单独一行时不包 <p>，图片地址换成自家服务器的"""
    out = []
    for line in text.split('\n'):
        line = line.strip()
        if not line:
            continue
        segs, pos = [], 0
        for m in IMG_TAG.finditer(line):
            segs.append(htmlmod.escape(line[pos:m.start()], quote=False))
            segs.append(f'<img src="{local_src(m.group(0), url_map)}">')
            pos = m.end()
        segs.append(htmlmod.escape(line[pos:], quote=False))
        body = ''.join(segs).strip()
        only_img = not IMG_TAG.sub('', line).strip()
        out.append(body if only_img else f'<p>{body}</p>')
    return ''.join(out)


def common_material(a, b):
    """两道题题干开头相同、到某个换行为止的部分（材料和小题之间有换行）"""
    n = 0
    for x, y in zip(a, b):
        if x != y:
            break
        n += 1
    k = a[:n].rfind('\n')
    return a[:k] if k > 0 else ''


def read_rows(path):
    ws = load_workbook(path, read_only=True).worksheets[0]
    rows = list(ws.iter_rows(values_only=True))
    head = [cell(h) for h in rows[0]]
    need = ['ID', '题目', '题型', '分数', '难度', '选项A', '选项B', '选项C', '选项D', '选项E', '答案', '解析', '科目', '一级目录', '二级目录']
    missing = [h for h in need if h not in head]
    if missing:
        sys.exit(f'{path} 缺少列：{missing}')
    idx = {h: head.index(h) for h in need}
    text_cols = {'题目', '选项A', '选项B', '选项C', '选项D', '选项E', '解析'}
    return [{h: (tex_to_text if h in text_cols else str)(cell(r[idx[h]]) if idx[h] < len(r) else '') for h in need}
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
    out_rows, seen = [], set()
    for course in courses:
        for q in read_rows(os.path.join(SRC, d, course + '.xlsx')):
            qid = q['ID']
            if qid in spec.get('skip', []):
                notes.append(f'{d} {qid} 按 spec skip 跳过')
                continue
            for a, b in spec.get('replace', {}).get(qid, []):  # 修源数据：[[原文, 改成], ...]
                if a not in q['题目']:
                    sys.exit(f'{d} {qid} spec replace 的原文在题干里找不到：{a[:30]}')
                q['题目'] = q['题目'].replace(a, b)
                notes.append(f'{d} {qid} 题干按 spec 修正')
            if qid in spec.get('options', {}):  # 选项画在题干图里、源数据选项为空时补上（如「选项A」…）
                for k, v in zip('ABCDE', spec['options'][qid] + [''] * 5):
                    q['选项' + k] = v
                notes.append(f'{d} {qid} 选项按 spec 补')
            # 科目 / 章节：科目型默认 科目列 / 一级目录；courseFrom 一级目录 时 一级目录 / 二级目录；试卷型章节是二级目录（套卷名）
            course_name, chapter = course, q['一级目录']
            by_type = paper or spec.get('courseFrom') == '一级目录' or spec.get('chapterFrom') == '二级目录'
            if paper or spec.get('chapterFrom') == '二级目录':
                chapter = q['二级目录']
            elif spec.get('courseFrom') == '一级目录':
                course_name = q['一级目录']
                chapter = q['二级目录']
            course_name = spec.get('renameCourse', {}).get(course_name, course_name)
            cmap = spec.get('chapterMap', {})
            chapter = cmap.get(f"{q['一级目录']}/{q['二级目录']}", cmap.get(f"{q['一级目录']}/*", chapter))
            chapter = spec.get('renameChapter', {}).get(chapter, chapter)
            if 'include' in spec and chapter not in spec['include'].get(course_name, []):
                continue
            seen.add((course_name, chapter))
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
                if t == '单选' and len(answer) > 1:
                    t = '多选'
                notes.append(f'{d} {qid} 答案按 spec 设为 {answer}')
            if t != '主观' and not answer:
                sys.exit(f'{d} {qid} 缺答案，解析里也找不到，请在 spec 的 answers 里补')
            if by_type:
                section = {'单选': '单选题', '多选': '多选题', '判断': '判断题', '主观': '问答题'}[t]
            else:
                section = spec.get('renameSection', {}).get(q['二级目录'], q['二级目录'])
                if section == '不分小节':  # 刷刷的占位词：留空，用户端按题型（单选题 / 多选题…）分组
                    section = ''
            if len(section) > 32 or len(chapter) > 128 or len(course_name) > 64:
                sys.exit(f'{d} 名称太长（科目 ≤64、章节 ≤128、小节 ≤32 字），请在 spec 里改短：{course_name} / {chapter} / {section}')
            out_rows.append([course_name, chapter, section, t, stem] + opts + [answer if t != '主观' else '', analysis,
                                                                              q['分数'], q['难度'], ''])
    url_map = json.load(open(spec['imageMap'])) if spec.get('imageMap') else {}
    mats = [''] * len(out_rows)
    # 篇章阅读文章错位：按小节顺序走，题干里出现「第X篇」时，后面那段是下一篇文章
    passages = spec.get('passages', {})
    drop, cur, cur_sec = set(), None, None
    for i, r in enumerate(out_rows):
        marker = passages.get(f'{r[0]}/{r[1]}')
        if not marker:
            cur_sec = None
            continue
        if (r[0], r[1], r[2]) != cur_sec:
            cur, cur_sec = None, (r[0], r[1], r[2])
        m = re.search(marker, r[4])
        if cur:
            mats[i] = cur
        else:
            drop.add(i)
        if m:
            art = r[4][m.start():].strip()
            art = re.sub(r'^(' + marker + r')\s*', r'\1\n', art)
            cur = re.sub(r'(回答下列各题。)(?!\n)', r'\1\n', art, count=1)
            r[4] = r[4][:m.start()].rstrip()
    if drop:
        notes.append(f'{d} 篇章阅读有 {len(drop)} 题源数据里没有文章，跳过')
    # 共用材料：同一小节相邻题题干开头相同的部分
    wanted = set(spec.get('material', []))
    orig = [r[4] for r in out_rows]  # 拿原题干比对：前一题拆掉材料后就和后一题对不上了
    for i, r in enumerate(out_rows):
        if mats[i] or not ({f'{r[0]}/{r[1]}', f'{r[0]}/*'} & wanted):
            continue
        best = ''
        for j in (i - 1, i + 1):
            if 0 <= j < len(out_rows) and out_rows[j][:3] == r[:3] and j not in drop:
                c = common_material(orig[i], orig[j])
                if len(c) > len(best):
                    best = c
        if best and r[4][len(best):].strip():
            mats[i] = best.strip()
            r[4] = r[4][len(best):].strip()
    if wanted or passages:
        cnt = Counter(f'{r[0]}/{r[1]}' for i, r in enumerate(out_rows) if mats[i])
        tot = Counter(f'{r[0]}/{r[1]}' for i, r in enumerate(out_rows) if i not in drop and
                      ({f'{r[0]}/{r[1]}', f'{r[0]}/*'} & wanted or f'{r[0]}/{r[1]}' in passages))
        for k in tot:
            print(f'  材料：{k} {cnt[k]}/{tot[k]} 题带材料')
    for i, r in enumerate(out_rows):
        if mats[i]:
            r[4] = '<blockquote>' + to_html(mats[i], url_map) + '</blockquote>' + to_html(r[4], url_map)
        elif IMG_TAG.search(r[4]):
            r[4] = to_html(r[4], url_map)
        if IMG_TAG.search(r[11]):
            r[11] = to_html(r[11], url_map)
        if any(IMG_TAG.search(o) for o in r[5:10]):
            sys.exit(f'{d} 有选项里带图片，选项只能存纯文字：{r[:3]}')
    out_rows = [r for i, r in enumerate(out_rows) if i not in drop]
    if spec.get('dedupe'):  # 同一章里题干、选项、答案完全相同的题只留第一道（刷刷有的小节把一段题原样重复了一遍）
        first, keep = set(), []
        for r in out_rows:
            k = (r[0], r[1], re.sub(r'\s', '', r[4]), tuple(r[5:11]))
            if k not in first:
                first.add(k)
                keep.append(r)
        if len(keep) < len(out_rows):
            notes.append(f'{d} 同一章里重复的题 {len(out_rows) - len(keep)} 道，只留一道')
        out_rows = keep
    if spec.get('chapterOrder'):  # 章节按指定顺序排（稳定排序，没列出的排在后面）
        order = {h: i for i, h in enumerate(spec['chapterOrder'])}
        unknown = [h for h in order if h not in {r[1] for r in out_rows}]
        if unknown:
            sys.exit(f'{d} chapterOrder 里这些章节在源文件里找不到：{unknown}')
        out_rows.sort(key=lambda r: order.get(r[1], len(order)))
    # 后台导入会整份文件拒收：单选 / 多选至少 2 个选项、答案字母都在选项里
    bad = []
    for r in out_rows:
        if r[3] in ('单选', '多选'):
            keys = 'ABCDE'[:sum(1 for o in r[5:10] if o)]
            if len(keys) < 2 or any(a not in keys for a in r[10]):
                bad.append(f'{r[0]} / {r[1]} / {r[2]}：{len(keys)} 个选项，答案 {r[10]}，题干 {re.sub(r"<[^>]+>", "", r[4])[-40:]}')
    if bad:
        sys.exit(f'{d} 有 {len(bad)} 题选项或答案不对，后台会拒收（用 spec skip / options / answers 处理）：\n  ' + '\n  '.join(bad))
    missing = [f'{c} / {h}' for c, hs in spec.get('include', {}).items() for h in hs if (c, h) not in seen]
    if missing:
        sys.exit(f'{d} include 里这些章节在源文件里找不到：{missing}')
    # 按 科目+章节 连续分组切文件，单个文件不超过 MAX_ROWS
    groups = []
    for r in out_rows:
        key = (r[0], r[1])
        if groups and groups[-1][0] == key:
            groups[-1][1].append(r)
        else:
            groups.append((key, [r]))
    if spec.get('appendTo'):
        # 追加到线上已有题库：每章一个文件、一条 plan（import_banks.py 发现线上已有同名章节就跳过）
        for i, ((c, h), g) in enumerate(groups, 1):
            if len(g) > MAX_ROWS:
                sys.exit(f'{d} 章节「{h}」超过 {MAX_ROWS} 题，追加模式不支持拆分')
            wb = Workbook()
            ws = wb.active
            ws.append(HEADER)
            for r in g:
                ws.append(r)
            fn = f'{d}_{i}.xlsx'
            wb.save(os.path.join(OUT, fn))
            plan.append({'oldId': d, 'name': spec['name'], 'module': spec['module'], 'category': spec['category'],
                         'type': 2 if paper else 1, 'sort': spec.get('sort', 0), 'appendTo': spec['appendTo'],
                         'appendChapter': h, 'rows': len(g), 'files': [fn]})
            print(f'{d} → 题库 {spec["appendTo"]} 追加「{c} / {h}」：{len(g)} 题 {dict(Counter(r[3] for r in g))}')
        continue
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

if MISSING_IMAGES:
    with open(os.path.join(OUT, 'images.txt'), 'w') as f:
        f.write('\n'.join(MISSING_IMAGES) + '\n')
    if os.path.exists(os.path.join(OUT, 'plan.json')):
        os.remove(os.path.join(OUT, 'plan.json'))
    sys.exit(f'有 {len(MISSING_IMAGES)} 张图片还没下载到自家服务器（地址在 out/images.txt），下载后在 spec 的 imageMap 里给出映射再跑')
json.dump(plan, open(os.path.join(OUT, 'plan.json'), 'w'), ensure_ascii=False, indent=1)
for n in notes:
    print('  说明：' + n)
