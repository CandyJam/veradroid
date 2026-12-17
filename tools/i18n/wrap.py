#!/usr/bin/env python3
"""给 VeraHome 里直接上屏的中文套上 L.t(...)（docs/i18n.md 2.2）。可以重复跑：已经套过的不再套。

规则：
  * .setText( / .setHint( / .setContentTitle( / .setContentText( / .setTicker( / drawText( 的第一个参数，
    Toast.makeText(x, 的第二个参数：参数里有中文字面量才套（输入框里用户自己的字、书的正文不动）。
  * HELPERS 里的文件（控件工厂，参数是别处传进来的中文）：上面这些调用不管参数是不是字面量都套，
    EditText 相关的行（变量名含 edit / input / field / query）除外。
用法：tools/i18n/wrap.py [--check] [源码目录]
  --check 只列出还没套的地方，有就退出码 1（发版前检查用）。
主线合并冲突时：先取主线那边的文件，再跑一遍本脚本。
"""
import os, re, sys

CALLS = [r'\.setText\(', r'\.setHint\(', r'\.setContentTitle\(', r'\.setContentText\(', r'\.setTicker\(', r'\bdrawText\(']
SECOND_ARG = [r'\bToast\.makeText\(']
HELPERS = {'Blocks.java', 'Panel.java', 'BlocksPanel.java', 'Icons.java', 'TaskCards.java', 'BlocksCards.java'}
SKIP_FILES = {'L.java', 'I18nTable.java', 'Zh.java', 'Lunar.java'}  # Lunar：农历干支、节气名是数据，另行处理
CJK = re.compile(r'[一-鿿　-〿！-～]')
EDITY = re.compile(r'(edit|input|field|query|\bin\b|\bet\b|search)', re.I)


def scan_arg(s, i):
    """s[i] 是参数开头；返回参数结束位置（顶层逗号或右括号）。"""
    depth = 0
    n = len(s)
    while i < n:
        c = s[i]
        if c == '"':
            i += 1
            while i < n and s[i] != '"':
                i += 2 if s[i] == '\\' else 1
        elif c == "'":
            i += 1
            while i < n and s[i] != "'":
                i += 2 if s[i] == '\\' else 1
        elif c in '([{':
            depth += 1
        elif c in ')]}':
            if depth == 0:
                return i
            depth -= 1
        elif c == ',' and depth == 0:
            return i
        i += 1
    return -1


def has_cjk_literal(arg):
    for m in re.finditer(r'"((?:[^"\\]|\\.)*)"', arg):
        if CJK.search(m.group(1)):
            return True
    return False


def process(path, check):
    name = os.path.basename(path)
    if name in SKIP_FILES:
        return []
    src = open(path, encoding='utf-8').read()
    helper = name in HELPERS
    edits = []  # (start, end)
    for pats, second in ((CALLS, False), (SECOND_ARG, True)):
        for p in pats:
            for m in re.finditer(p, src):
                # 跳过注释行
                ls = src.rfind('\n', 0, m.start()) + 1
                line = src[ls:src.find('\n', m.start())]
                if line.lstrip().startswith(('//', '*', '/*')) or ' = L.t(' in line:
                    continue   # 注释；或者同一行已经先翻好再比较（“s = L.t(s); if (!s.contentEquals(tv.getText())) tv.setText(s)”）
                a = m.end()
                if second:
                    e = scan_arg(src, a)
                    if e < 0 or src[e] != ',':
                        continue
                    a = e + 1
                while a < len(src) and src[a] == ' ':
                    a += 1
                e = scan_arg(src, a)
                if e < 0:
                    continue
                arg = src[a:e].strip()
                if not arg or arg.startswith('L.t(') or arg.startswith('L.f(') or arg == '""' or arg == 'null':
                    continue
                lit = has_cjk_literal(arg)
                if not lit:
                    if not helper or p == r'\bdrawText\(':
                        continue
                    recv = src[max(ls, m.start() - 40):m.start()]
                    if EDITY.search(recv) or re.fullmatch(r'-?\d+|R\.string\.\w+|\w+\.length\(\)', arg):
                        continue
                edits.append((a, a + len(src[a:e].rstrip())))
    if not edits:
        return []
    edits.sort()
    out = []
    if check:
        for a, e in edits:
            out.append('%s:%d: %s' % (path, src.count('\n', 0, a) + 1, src[a:e][:80]))
        return out
    for a, e in reversed(edits):
        src = src[:a] + 'L.t(' + src[a:e] + ')' + src[e:]
        out.append(path)
    open(path, 'w', encoding='utf-8').write(src)
    return out


def main():
    args = [x for x in sys.argv[1:] if not x.startswith('--')]
    check = '--check' in sys.argv
    root = args[0] if args else os.path.join(os.path.dirname(__file__), '../../android/packages/VeraHome/src/com/veradroid/home')
    res = []
    for f in sorted(os.listdir(root)):
        if f.endswith('.java'):
            res += process(os.path.join(root, f), check)
    if check:
        for r in res:
            print(r)
        print('not wrapped: %d' % len(res), file=sys.stderr)
        sys.exit(1 if res else 0)
    print('wrapped %d calls' % len(res))


if __name__ == '__main__':
    main()
