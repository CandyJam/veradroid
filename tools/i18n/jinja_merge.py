#!/usr/bin/env python3
"""把被变量切碎的 _() 合成一句带占位的词条（docs/i18n.md 2.4），并给中文字面量、动态中文变量套 _()。

  tools/i18n/jinja_merge.py cloud/templates/x.html ...   就地改写（可重复跑）

  {{ _('共') }} {{ total }} {{ _('项已审核') }}  →  {{ _('共 {a} 项已审核', a=total) }}
  {{ '撤回' if x else '下架' }}                  →  {{ _('撤回') if x else _('下架') }}
  {{ error }}                                    →  {{ _(error) }}（DYN 里列的变量）
"""
import re, sys

CJK = re.compile(r'[一-鿿]')
EXPR = re.compile(r'\{\{(.*?)\}\}', re.S)
CALL = re.compile(r"^\s*_\(\s*'((?:[^'\\]|\\.)*)'\s*\)\s*$")
DYN = {'error', 'msg', 'message', 'label', 'e.t', 'e.kind', 'e.why', 'item.status_label', 'kind_name',
       'kinds[row.kind]', 'category.description', 'category.name', 'c.name', 'c.description'}
NAMES = 'abcdefgh'


def lit(expr):
    """表达式里的中文字面量 'xx' → _('xx')。"""
    return re.sub(r"(?<![\w(])'((?:[^'\\]|\\.)*[一-鿿](?:[^'\\]|\\.)*)'", r"_('\1')", expr)


def merge_segment(seg):
    parts = re.split(r'(\{\{.*?\}\})', seg, flags=re.S)
    calls = [p for p in parts if p.startswith('{{') and CALL.match(p[2:-2])]
    others = [p for p in parts if p.startswith('{{') and not CALL.match(p[2:-2])]
    if not calls or not others or len(others) > len(NAMES):
        return None
    m = re.match(r'^(\s*)(.*?)(\s*)$', seg, re.S)
    lead, body, tail = m.groups()
    key, args, i = '', [], 0
    for p in re.split(r'(\{\{.*?\}\})', body, flags=re.S):
        if not p:
            continue
        if p.startswith('{{'):
            c = CALL.match(p[2:-2])
            if c:
                key += c.group(1)
            else:
                n = NAMES[i]; i += 1
                key += '{' + n + '}'
                args.append('%s=%s' % (n, lit(p[2:-2].strip())))
        else:
            if "'" in p or '{' in p or '}' in p:
                return None
            key += p
    return lead + "{{ _('%s', %s) }}" % (key, ', '.join(args)) + tail


def fix_text(s):
    out = []
    for tok in re.split(r'(<[^<>]*>|\{%.*?%\})', s, flags=re.S):
        if tok.startswith('<') or tok.startswith('{%') or '{{' not in tok:
            out.append(tok)
            continue
        merged = merge_segment(tok)
        out.append(merged if merged is not None else tok)
    return ''.join(out)


def fix_exprs(s):
    def one(m):
        e = m.group(1).strip()
        if e in DYN:
            return '{{ _(%s) }}' % e
        if e.startswith("kinds.get("):
            return '{{ _(%s) }}' % e
        if CALL.match(e) or not CJK.search(e):
            return m.group(0)
        return '{{ ' + lit(e) + ' }}'
    return EXPR.sub(one, s)


def run(src):
    pos, out = 0, []
    for m in re.finditer(r'<(script|style)\b.*?</\1>', src, re.S | re.I):
        out.append(fix_exprs(fix_text(src[pos:m.start()])))
        out.append(m.group(0))
        pos = m.end()
    out.append(fix_exprs(fix_text(src[pos:])))
    return ''.join(out)


if __name__ == '__main__':
    for p in sys.argv[1:]:
        s = open(p, encoding='utf-8').read()
        n = run(s)
        if n != s:
            open(p, 'w', encoding='utf-8').write(n)
            print('fixed', p)
