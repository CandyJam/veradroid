'use strict';
// 书库工具的纯逻辑：重复书分组、排序、名字处理。
const path = require('path');

function extOf(name) { const m = String(name).match(/\.([a-z0-9-]+)$/i); return m ? m[1].toLowerCase() : ''; }

/** 用来判断“同一本书”的名字：去扩展名、去“ (1)”“-副本”“_copy”等、去书名号空格、转小写 */
function normTitle(name) {
  let s = path.posix.basename(String(name)).replace(/\.[^.]+$/, '');
  s = s.replace(/[_\-\s]*(\(\d+\)|（\d+）|副本|copy|拷贝)$/i, '');
  s = s.replace(/[《》「」【】\[\]_\-—·.\s]+/g, '').toLowerCase();
  return s;
}

/** 同大小的书分组（只有这些才值得算哈希）。books = [{path, size}] */
function sizeCandidates(books) {
  const by = new Map();
  for (const b of books) { if (!b.size) continue; const k = b.size; if (!by.has(k)) by.set(k, []); by.get(k).push(b); }
  return Array.from(by.values()).filter((g) => g.length > 1).flat();
}

/**
 * 找重复：
 *   same  —— 大小和哈希都一样（内容完全相同），建议只留一份（默认勾上除第一份以外的）
 *   name  —— 名字一样但格式 / 内容不同（如 三体.epub 和 三体.azw3），不默认勾，让用户自己挑
 * books = [{path, name, size, mtime}]，hashes = { path: sha1 }
 * 返回 [{ reason, key, items: [{...book, suggest}] }]
 */
function findDuplicates(books, hashes) {
  const groups = [];
  const inSame = new Set();
  const byHash = new Map();
  for (const b of books) {
    const h = hashes && hashes[b.path];
    if (!h) continue;
    const k = b.size + ':' + h;
    if (!byHash.has(k)) byHash.set(k, []);
    byHash.get(k).push(b);
  }
  for (const [k, list] of byHash) {
    if (list.length < 2) continue;
    // 留哪份：路径最短（一般是 documents 根目录里那份），一样短留最早的
    const sorted = list.slice().sort((a, b) => a.path.length - b.path.length || (a.mtime || 0) - (b.mtime || 0));
    sorted.forEach((b) => inSame.add(b.path));
    groups.push({ reason: 'same', key: k, items: sorted.map((b, i) => Object.assign({}, b, { suggest: i > 0 })) });
  }
  const byName = new Map();
  for (const b of books) {
    const k = normTitle(b.name || b.path);
    if (!k) continue;
    if (!byName.has(k)) byName.set(k, []);
    byName.get(k).push(b);
  }
  for (const [k, list] of byName) {
    if (list.length < 2) continue;
    // 全都已经在同一个“内容相同”组里了就不重复列
    const rest = list.filter((b) => !inSame.has(b.path));
    if (rest.length === 0) continue;
    groups.push({ reason: 'name', key: k, items: list.map((b) => Object.assign({}, b, { suggest: false })) });
  }
  return groups;
}

/** key = size | ext | mtime | name；dir = asc | desc */
function sortBooks(list, key, dir) {
  const m = dir === 'asc' ? 1 : -1;
  const f = {
    size: (a, b) => (a.size || 0) - (b.size || 0),
    mtime: (a, b) => (a.mtime || 0) - (b.mtime || 0),
    ext: (a, b) => extOf(a.name).localeCompare(extOf(b.name)) || a.name.localeCompare(b.name, 'zh-CN'),
    name: (a, b) => a.name.localeCompare(b.name, 'zh-CN'),
  }[key] || ((a, b) => (a.mtime || 0) - (b.mtime || 0));
  return list.slice().sort((a, b) => m * f(a, b));
}

/** 按格式统计 { epub: {count, size}, ... } */
function formatStats(list) {
  const s = {};
  for (const b of list) { const e = extOf(b.name) || '其他'; s[e] = s[e] || { count: 0, size: 0 }; s[e].count++; s[e].size += b.size || 0; }
  return s;
}

/** documents 里的路径能不能删：必须在 documents 下、不是隐藏的、不是脚本 */
function deletablePath(rel) {
  const p = String(rel || '');
  if (!p.startsWith('documents/') || /(^|\/)\.\.?(\/|$)/.test(p) || /\\/.test(p)) return false;
  if (p.split('/').some((x) => x.startsWith('.'))) return false;
  if (/\.sh$/i.test(p)) return false;
  return true;
}

/** “原文件备份”的名字：书.txt → 书.txt.orig（已有就 .orig-2…） */
function origName(name, existing) {
  const ex = new Set((existing || []).map((x) => x.toLowerCase()));
  let n = name + '.orig', i = 2;
  while (ex.has(n.toLowerCase())) n = name + '.orig-' + (i++);
  return n;
}

module.exports = { extOf, normTitle, sizeCandidates, findDuplicates, sortBooks, formatStats, deletablePath, origName };
