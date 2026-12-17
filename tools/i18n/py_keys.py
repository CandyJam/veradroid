#!/usr/bin/env python3
"""列出官网 Python 代码里会显示到页面上的中文（报错、提示、状态名、失败代码说明），供 cloud/i18n/*.json 补词条。

  tools/i18n/py_keys.py              全部
  tools/i18n/py_keys.py todo en|ja   词条表里还没有的

模板里这些值都过一道 {{ _(error) }} / {{ _(x.t) }}；脚本里 vdT(j.error)。f-string（带变量）的不收，显示中文原文。
"""
import ast, json, os, re, sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..'))
FILES = ['cloud/app.py', 'cloud/err_pages.py']
CJK = re.compile(r'[一-鿿]')
NAMED = {'US_KINDS', 'FB_APPEND_SOURCE_TEXT', 'US_STATUS', 'KIND_TEXT', 'TRACKER_STATUS_LABELS', 'FEEDBACK_CATEGORIES', 'FEEDBACK_STATUS_TEXT',
         'INSTALL_ERRORS', 'STORE_TAGS', 'FEEDBACK_MODELS', 'APP_REQ_MODELS', 'COMMUNITY_DEFAULT_CATEGORIES', 'DEFAULT_CATEGORIES'}
KW = {'error', 'msg', 'message', 'err'}
NAMES = {'err', 'error', 'msg', 'message', 'qerr'}


CONSTS = {}   # 模块级字符串常量（_OFFLINE 之类），拼接时代入


def fold(n):
    """"a" + _OFFLINE + "。" 这样的拼接算成整句；算不出返回 None。"""
    if isinstance(n, ast.Constant) and isinstance(n.value, str):
        return n.value
    if isinstance(n, ast.Name):
        return CONSTS.get(n.id)
    if isinstance(n, ast.BinOp) and isinstance(n.op, ast.Add):
        a, b = fold(n.left), fold(n.right)
        return a + b if a is not None and b is not None else None
    return None


def strs(node):
    """node 里所有带中文的字符串；拼接表达式整体算出来，不拆成片段。"""
    stack = [node]
    while stack:
        n = stack.pop()
        if isinstance(n, ast.BinOp):
            v = fold(n)
            if v is not None:
                if CJK.search(v):
                    yield v
                continue
        if isinstance(n, ast.Constant) and isinstance(n.value, str) and CJK.search(n.value):
            yield n.value
        stack.extend(ast.iter_child_nodes(n))


def collect():
    out = []
    for f in FILES:
        tree = ast.parse(open(os.path.join(ROOT, f), encoding='utf-8').read())
        for n in tree.body:
            if isinstance(n, ast.Assign) and len(n.targets) == 1 and isinstance(n.targets[0], ast.Name):
                v = fold(n.value)
                if v is not None:
                    CONSTS[n.targets[0].id] = v
        for n in ast.walk(tree):
            got = []
            if isinstance(n, ast.Assign) and any(isinstance(t, ast.Name) and t.id in NAMED for t in n.targets):
                got = strs(n.value)
            elif isinstance(n, ast.Assign) and any(isinstance(t, ast.Name) and t.id in NAMES for t in n.targets):
                if isinstance(n.value, (ast.Constant, ast.IfExp, ast.BoolOp)):
                    got = strs(n.value)
            elif isinstance(n, ast.keyword) and n.arg in KW and not isinstance(n.value, ast.JoinedStr):
                got = strs(n.value)
            elif isinstance(n, ast.Call) and getattr(n.func, 'attr', getattr(n.func, 'id', '')) == 'quote':
                got = [a.value for a in n.args if isinstance(a, ast.Constant) and isinstance(a.value, str)]
            elif isinstance(n, ast.Dict):
                for k, v in zip(n.keys, n.values):
                    if isinstance(k, ast.Constant) and k.value in ('error', 'message', 'msg') and isinstance(v, ast.Constant):
                        got = list(got) + [v.value]
            elif isinstance(n, ast.For) and isinstance(n.target, ast.Tuple) and {'name', 'desc'} <= {getattr(e, 'id', '') for e in n.target.elts}:
                got = strs(n.iter)  # 社区默认分区
            elif isinstance(n, ast.Tuple) and n.elts and isinstance(n.elts[0], ast.Constant) and n.elts[0].value == 'err':
                got = strs(n)
            elif isinstance(n, ast.Constant) and isinstance(n.value, str) and n.value.startswith('/') and '?msg=' in n.value:
                got = [n.value.split('?msg=', 1)[1].split('#')[0]]
            for s in got:
                if isinstance(s, str) and CJK.search(s) and s not in out:
                    out.append(s)
    return out


if __name__ == '__main__':
    ks = collect()
    if len(sys.argv) > 2 and sys.argv[1] == 'todo':
        have = json.load(open(os.path.join(ROOT, 'cloud/i18n', sys.argv[2] + '.json'), encoding='utf-8'))
        ks = [k for k in ks if k not in have]
    for k in ks:
        print(k.replace('\n', '\\n'))
