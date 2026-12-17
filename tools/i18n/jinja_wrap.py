#!/usr/bin/env python3
"""把官网模板里的中文短文案套上 {{ _('…') }}（docs/i18n.md 2.4），并抽出词条。

  tools/i18n/jinja_wrap.py wrap  cloud/templates/base.html ...   就地改写（可重复跑，套过的不再套）
  tools/i18n/jinja_wrap.py keys  cloud/templates/base.html ...   列出 _() 里的全部中文键
  tools/i18n/jinja_wrap.py todo  en|ja cloud/templates/*.html      cloud/i18n/<lang>.json 里还没有的键

只处理：标签之间的文字、title / aria-label / placeholder / alt / content（meta）属性。
<script> <style> 里面、{% %} {{ }} 里面不动。整页翻译（index.en.html 这类）不用这个工具。
"""
import html, json, os, re, sys

CJK = re.compile(r'[一-鿿　-〿！-～]')
ATTRS = ('title', 'aria-label', 'placeholder', 'alt', 'content', 'data-label', 'data-confirm')
ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..'))


def q(s):
    return "{{ _('" + s.replace('\\', '\\\\').replace("'", "\\'") + "') }}"


def wrap_text(t):
    """一段标签之间的文字（可能夹着 {{ }} / {% %}）。"""
    out = []
    for part in re.split(r'(\{\{.*?\}\}|\{%.*?%\})', t, flags=re.S):
        if part.startswith('{{') or part.startswith('{%') or not CJK.search(part):
            out.append(part)
            continue
        m = re.match(r'^(\s*)(.*?)(\s*)$', part, re.S)
        lead, body, tail = m.groups()
        if not body:   # 只有全角空格这类空白：原样留着，不出空键
            out.append(part)
            continue
        out.append(lead + q(html.unescape(body)) + tail)
    return ''.join(out)


def wrap(src):
    out = []
    pos = 0
    # 跳过 script / style 整块
    for m in re.finditer(r'<(script|style)\b.*?</\1>', src, re.S | re.I):
        out.append(wrap_html(src[pos:m.start()]))
        out.append(m.group(0))
        pos = m.end()
    out.append(wrap_html(src[pos:]))
    return ''.join(out)


def wrap_html(s):
    res = []
    for tok in re.split(r'(<(?:[^<>{]|\{%.*?%\}|\{\{.*?\}\}|\{)*>|\{%.*?%\})', s, flags=re.S):
        if tok.startswith('{%'):
            # {% block title %}中文{% endblock %} 这类：block 标签本身不动
            res.append(tok)
        elif tok.startswith('<'):
            def attr(m):
                v = m.group(3)
                if not CJK.search(v) or '{{' in v or '{%' in v:
                    return m.group(0)
                return '%s=%s%s%s' % (m.group(1), m.group(2), q(html.unescape(v)).replace('"', '&quot;') if m.group(2) == '"' else q(html.unescape(v)), m.group(2))
            res.append(re.sub(r'\b(%s)=(["\'])(.*?)\2' % '|'.join(ATTRS), attr, tok))
        else:
            res.append(wrap_text(tok))
    return ''.join(res)


KEY = re.compile(r"""(?<![\w.])_\(\s*'((?:[^'\\]|\\.)*)'""")   # {{ }} 里任何位置的 _('…')


def keys(paths):
    ks = []
    for p in paths:
        for m in KEY.finditer(open(p, encoding='utf-8').read()):
            k = m.group(1).replace("\\'", "'").replace('\\\\', '\\')
            if k not in ks:
                ks.append(k)
    return ks


def main():
    cmd = sys.argv[1]
    if cmd == 'wrap':
        for p in sys.argv[2:]:
            s = open(p, encoding='utf-8').read()
            n = wrap(s)
            if n != s:
                open(p, 'w', encoding='utf-8').write(n)
                print('wrapped', p)
    elif cmd == 'keys':
        for k in keys(sys.argv[2:]):
            print(k)
    elif cmd == 'todo':
        lang = sys.argv[2]
        jp = os.path.join(ROOT, 'cloud/i18n', lang + '.json')
        have = json.load(open(jp, encoding='utf-8')) if os.path.exists(jp) else {}
        for k in keys(sys.argv[3:]):
            if k not in have:
                print(k)
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == '__main__':
    main()
