#!/usr/bin/env python3
"""抽出 VeraHome 里要翻译的中文（docs/i18n.md 2.2），和词条表对比。

  tools/i18n/extract.py list            打印全部原文（一行一条，换行写成 \\n），带出现次数
  tools/i18n/extract.py todo en|ja      打印词条表里还没有的原文
  tools/i18n/extract.py stats           每种语言的覆盖率
  tools/i18n/extract.py merge en|ja F   把 F（原文<TAB>译文）并进 assets/i18n/<lang>.txt（已有的以 F 为准），按原文排序写回

原文的来历：Java 字符串字面量里含中文的；用 + 拼起来的整句也收一条句式，变量写成 {0} {1}…
跳过：注释、日志（Log.* / t( / slog）、明显的逻辑键（.equals( / case / startsWith( / contains( / matches( / split(）。
"""
import os, re, sys
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '../..'))
SRC = os.path.join(ROOT, 'android/packages/VeraHome/src/com/veradroid/home')
ASSETS = os.path.join(ROOT, 'android/packages/VeraHome/assets/i18n')
CJK = re.compile(r'[\u4e00-\u9fff]')
SKIP_FILES = {'L.java', 'I18nTable.java', 'Zh.java'}
LOGLIKE = re.compile(r'(\bLog\.[dewiv]\(|\bslog\(|\bdlog\(|\blog\(|\bt\(\s*"|\.equals\(\s*"[^"]*$|\bcase\s+"|startsWith\(|endsWith\(|\.contains\(|\.matches\(|\.split\(|\.indexOf\(|replaceAll\(|Pattern\.compile)')
LIT = re.compile(r'"((?:[^"\\\n]|\\.)*)"')


def jstr(s):
    """Java 字面量内容 → 真实字符串（\\n 等）。"""
    out = []
    i = 0
    while i < len(s):
        c = s[i]
        if c == '\\' and i + 1 < len(s):
            n = s[i + 1]
            if n == 'u' and i + 5 < len(s):
                out.append(chr(int(s[i + 2:i + 6], 16))); i += 6; continue
            out.append({'n': '\n', 't': '\t', '"': '"', "'": "'", '\\': '\\', 'r': ''}.get(n, n)); i += 2; continue
        out.append(c); i += 1
    return ''.join(out)


def strip_comments(src):
    # 去掉 /* */ 和 // 注释，保留字符串和行号
    out = []
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '"':
            j = i + 1
            while j < n and src[j] != '"' and src[j] != '\n':
                j += 2 if src[j] == '\\' else 1
            out.append(src[i:j + 1]); i = j + 1
        elif c == "'":
            j = i + 1
            while j < n and src[j] != "'":
                j += 2 if src[j] == '\\' else 1
            out.append(src[i:j + 1]); i = j + 1
        elif src.startswith('//', i):
            j = src.find('\n', i)
            j = n if j < 0 else j
            out.append(' ' * (j - i)); i = j
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2)
            j = n if j < 0 else j + 2
            out.append(re.sub(r'[^\n]', ' ', src[i:j])); i = j
        else:
            out.append(c); i += 1
    return ''.join(out)


def operand_right(s, i):
    """s[i] 开始的一个操作数，返回结束位置。"""
    n = len(s)
    while i < n and s[i] in ' \t\n':
        i += 1
    if i < n and s[i] == '"':
        m = LIT.match(s, i)
        return m.end() if m else -1
    if i < n and s[i] == '(':
        return balanced(s, i)
    j = i
    while j < n:
        if s[j].isalnum() or s[j] in '_.$':
            j += 1
        elif s[j] == '(':
            j = balanced(s, j)
            if j < 0:
                return -1
        elif s[j] == '[':
            j = balanced(s, j, '[', ']')
            if j < 0:
                return -1
        else:
            break
    return j if j > i else -1


def balanced(s, i, o='(', c=')'):
    d = 0
    n = len(s)
    while i < n:
        ch = s[i]
        if ch == '"':
            m = LIT.match(s, i)
            if not m:
                return -1
            i = m.end(); continue
        if ch == o:
            d += 1
        elif ch == c:
            d -= 1
            if d == 0:
                return i + 1
        i += 1
    return -1


def operand_left(s, e):
    """s[:e] 末尾的一个操作数，返回开始位置。"""
    i = e - 1
    while i >= 0 and s[i] in ' \t\n':
        i -= 1
    if i < 0:
        return -1
    if s[i] == '"':
        j = i - 1
        while j >= 0:
            if s[j] == '"' and s[j - 1] != '\\':
                return j
            j -= 1
        return -1
    end = i + 1
    while i >= 0:
        ch = s[i]
        if ch.isalnum() or ch in '_.$':
            i -= 1
        elif ch in ')]':
            o = '(' if ch == ')' else '['
            d = 0
            while i >= 0:
                if s[i] == ch:
                    d += 1
                elif s[i] == o:
                    d -= 1
                    if d == 0:
                        break
                i -= 1
            i -= 1
        else:
            break
    return i + 1 if i + 1 < end else -1


def chain_at(s, a, b):
    """以 s[a:b]（一个字面量）为中心，找出用 + 连起来的整条链：返回 [(kind, text)]。"""
    parts = [(a, b)]
    # 向左
    i = a
    while True:
        j = i - 1
        while j >= 0 and s[j] in ' \t\n':
            j -= 1
        if j < 0 or s[j] != '+' or (j > 0 and s[j - 1] in '+=') or (j + 1 < len(s) and s[j + 1] in '+='):
            break
        st = operand_left(s, j)
        if st < 0:
            break
        parts.insert(0, (st, j)); i = st
    # 向右
    i = b
    while True:
        j = i
        while j < len(s) and s[j] in ' \t\n':
            j += 1
        if j >= len(s) or s[j] != '+' or (j + 1 < len(s) and s[j + 1] in '+='):
            break
        en = operand_right(s, j + 1)
        if en < 0:
            break
        st = j + 1
        while s[st] in ' \t\n':
            st += 1
        parts.append((st, en)); i = en
    return parts


def extract():
    keys = Counter()
    where = {}
    for f in sorted(os.listdir(SRC)):
        if not f.endswith('.java') or f in SKIP_FILES:
            continue
        raw = open(os.path.join(SRC, f), encoding='utf-8').read()
        s = strip_comments(raw)
        seen_chain = set()
        for m in LIT.finditer(s):
            body = m.group(1)
            if not CJK.search(jstr(body)):
                continue
            ls = s.rfind('\n', 0, m.start()) + 1
            le = s.find('\n', m.end())
            line = s[ls:le]
            prefix = s[ls:m.start()]
            if LOGLIKE.search(prefix):
                continue
            lineno = s.count('\n', 0, m.start()) + 1
            lit = jstr(body)
            keys[lit] += 1
            where.setdefault(lit, '%s:%d' % (f, lineno))
            parts = chain_at(s, m.start(), m.end())
            if len(parts) > 1:
                span = (parts[0][0], parts[-1][1])
                if span in seen_chain:
                    continue
                seen_chain.add(span)
                tpl, k = [], 0
                for (pa, pb) in parts:
                    t = s[pa:pb].strip()
                    if t.startswith('"') and t.endswith('"') and LIT.fullmatch(t):
                        tpl.append(jstr(t[1:-1]))
                    else:
                        tpl.append('{%d}' % k); k += 1
                full = ''.join(tpl)
                full = re.sub(r'(\{\d\})(\{\d\})', r'\1\2', full)
                if k and k <= 9 and CJK.search(full) and not re.fullmatch(r'(\{\d\}\s*)+', full) and '{0}{1}' not in full:
                    keys[full] += 1
                    where.setdefault(full, '%s:%d' % (f, lineno))
    return keys, where


def esc(s):
    return s.replace('\\', '\\\\').replace('\n', '\\n').replace('\t', '\\t')


def unesc(s):
    out, i = [], 0
    while i < len(s):
        if s[i] == '\\' and i + 1 < len(s):
            n = s[i + 1]
            out.append('\n' if n == 'n' else '\t' if n == 't' else n); i += 2
        else:
            out.append(s[i]); i += 1
    return ''.join(out)


def load(lang):
    p = os.path.join(ASSETS, lang + '.txt')
    d = {}
    if os.path.exists(p):
        for l in open(p, encoding='utf-8'):
            l = l.rstrip('\n')
            if not l or l.startswith('#') or '\t' not in l:
                continue
            k, v = l.split('\t', 1)
            d[unesc(k)] = unesc(v)
    return d


def save(lang, d):
    os.makedirs(ASSETS, exist_ok=True)
    p = os.path.join(ASSETS, lang + '.txt')
    with open(p, 'w', encoding='utf-8') as o:
        o.write('# VeraHome %s strings: 中文原文<TAB>译文（docs/i18n.md；tools/i18n/extract.py merge 写入）\n' % lang)
        for k in sorted(d):
            if d[k]:
                o.write(esc(k) + '\t' + esc(d[k]) + '\n')


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else 'stats'
    if cmd in ('list', 'todo', 'stats'):
        keys, where = extract()
    if cmd == 'list':
        for k, n in keys.most_common():
            print('%s\t%d\t%s' % (esc(k), n, where[k]))
    elif cmd == 'todo':
        have = load(sys.argv[2])
        for k, n in keys.most_common():
            if k not in have:
                print('%s\t%s' % (esc(k), where[k]))
    elif cmd == 'stats':
        print('source strings: %d' % len(keys))
        for lang in ('en', 'ja'):
            have = load(lang)
            hit = sum(1 for k in keys if k in have)
            print('%s: %d / %d (%.0f%%), table %d' % (lang, hit, len(keys), 100.0 * hit / max(1, len(keys)), len(have)))
    elif cmd == 'merge':
        lang, f = sys.argv[2], sys.argv[3]
        d = load(lang)
        n = 0
        for l in open(f, encoding='utf-8'):
            l = l.rstrip('\n')
            if not l or l.startswith('#') or '\t' not in l:
                continue
            k, v = l.split('\t', 1)
            k, v = unesc(k), unesc(v)
            if k and v:
                d[k] = v; n += 1
        save(lang, d)
        print('merged %d into %s (%d)' % (n, lang, len(d)))
    else:
        print(__doc__); sys.exit(2)


if __name__ == '__main__':
    main()
