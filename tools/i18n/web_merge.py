#!/usr/bin/env python3
"""把 中文<TAB>English<TAB>日本語 的表并进 cloud/i18n/en.json、ja.json（已有的以表为准）。用法：web_merge.py 表.tsv"""
import json, os, sys
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../cloud/i18n')
tabs = {}
for lang in ('en', 'ja'):
    p = os.path.join(D, lang + '.json')
    tabs[lang] = json.load(open(p, encoding='utf-8')) if os.path.exists(p) else {}
n = 0
for line in open(sys.argv[1], encoding='utf-8'):
    line = line.rstrip('\n')
    if not line or line.startswith('#'):
        continue
    zh, en, ja = line.split('\t')
    tabs['en'][zh] = en
    tabs['ja'][zh] = ja
    n += 1
os.makedirs(D, exist_ok=True)
for lang, t in tabs.items():
    with open(os.path.join(D, lang + '.json'), 'w', encoding='utf-8') as o:
        json.dump(dict(sorted(t.items())), o, ensure_ascii=False, indent=1)
        o.write('\n')
print('merged', n)
