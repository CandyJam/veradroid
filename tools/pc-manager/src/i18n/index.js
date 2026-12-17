'use strict';
// 界面语言（docs/i18n.md）：中文是源语言；en.txt / ja.txt 是“中文原文<TAB>译文”（\n 写成 \\n），{0} {1} 是变量。
// 语言设置存在 userData/lang.txt：auto | zh | en | ja；auto = 跟系统语言（日文→ja，中文→zh，其它→en）。
const fs = require('fs');
const path = require('path');

const CODES = ['auto', 'zh', 'en', 'ja'];
let cache = {};

function load(lang) {
  if (lang === 'zh') return {};
  if (cache[lang]) return cache[lang];
  const t = {};
  const read = (l) => {
    let s = '';
    try { s = fs.readFileSync(path.join(__dirname, l + '.txt'), 'utf8'); } catch (_) { return; }
    for (const line of s.split('\n')) {
      if (!line || line[0] === '#') continue;
      const i = line.indexOf('\t');
      if (i <= 0) continue;
      const v = line.slice(i + 1).replace(/\\n/g, '\n');
      if (v) t[line.slice(0, i).replace(/\\n/g, '\n')] = v;
    }
  };
  read('en');                 // 日文缺的条目用英文
  if (lang !== 'en') read(lang);
  cache[lang] = t;
  return t;
}

function resolve(pref, sysLocale) {
  if (pref === 'zh' || pref === 'en' || pref === 'ja') return pref;
  const s = String(sysLocale || '').toLowerCase();
  if (s.startsWith('ja')) return 'ja';
  if (s.startsWith('zh') || !s) return 'zh';
  return 'en';
}

function makeT(table) {
  const X = {}, P = [];
  Object.keys(table).sort((a, b) => b.length - a.length).forEach((k) => {
    if (!/\{\d\}/.test(k)) { X[k] = table[k]; return; }
    const ids = [];
    const re = '^' + k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/\\\{(\d)\\\}/g, (m, i) => { ids.push(+i); return '([\\s\\S]+?)'; }) + '$';
    P.push([new RegExp(re), ids, table[k]]);
  });
  const tr = (s) => {
    if (typeof s !== 'string' || !/[一-鿿\u3000-\u303f\uff00-\uffef]/.test(s)) return s;
    if (Object.prototype.hasOwnProperty.call(X, s)) return X[s];
    for (const [re, ids, v] of P) {
      const r = re.exec(s);
      if (!r) continue;
      let out = v;
      ids.forEach((id, j) => { out = out.split('{' + id + '}').join(tr(r[j + 1])); });
      return out;
    }
    return s;
  };
  return tr;
}

module.exports = { CODES, load, resolve, makeT };
