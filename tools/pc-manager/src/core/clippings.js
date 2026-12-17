'use strict';
// Kindle 原生标注 documents/My Clippings.txt → 每本书一个 Markdown。纯逻辑。
// 每条格式（英文 / 中文界面都有）：
//   书名 (作者)
//   - Your Highlight on page 12 | Location 170-172 | Added on Sunday, January 1, 2023 1:23:45 PM
//   - 您在第 12 页（位置 #170-172）的标注 | 添加于 2023年1月1日星期日 下午1:23:45
//   （空行）
//   正文
//   ==========

const SEP = /^\s*={8,}\s*$/m;

function splitTitle(line) {
  const s = String(line || '').replace(/^﻿/, '').trim();
  // 最后一对括号是作者（半角或全角）；书名里本身也可能带括号，所以只取结尾那一对
  const m = s.match(/^(.*?)\s*[(（]([^()（）]*)[)）]\s*$/);
  if (m && m[1]) return { title: m[1].trim(), author: m[2].trim() };
  return { title: s || '未命名书籍', author: '' };
}

function parseMeta(line) {
  const s = String(line || '').replace(/^\s*-\s*/, '').trim();
  let type = 'highlight';
  if (/bookmark|书签|書籤/i.test(s)) type = 'bookmark';
  else if (/\bnote\b|笔记|筆記|备注/i.test(s)) type = 'note';
  else if (/highlight|标注|標注|标记|劃線|划线/i.test(s)) type = 'highlight';
  let m;
  const page = (m = s.match(/page\s+([\dIVXLCivxlc-]+)/i) || s.match(/第\s*([\d-]+)\s*页/)) ? m[1] : '';
  const location = (m = s.match(/location\s+([\d-]+)/i) || s.match(/位置\s*#?\s*([\d-]+)/)) ? m[1] : '';
  const time = (m = s.match(/(?:Added on|添加于|新增於|加入於)\s*(.+)$/i)) ? m[1].trim() : '';
  return { type, page, location, time };
}

/** 解析整份文件，返回条目数组 [{title, author, type, page, location, time, text}] */
function parse(text) {
  const out = [];
  const seen = new Set();
  const blocks = String(text || '').replace(/^﻿/, '').replace(/\r\n?/g, '\n').split(SEP);
  for (const b of blocks) {
    const lines = b.split('\n');
    while (lines.length && !lines[0].trim()) lines.shift();
    if (lines.length < 2) continue;
    const t = splitTitle(lines[0]);
    if (!/^\s*-/.test(lines[1])) continue;
    const meta = parseMeta(lines[1]);
    const body = lines.slice(2).join('\n').trim();
    if (!body && meta.type !== 'bookmark') continue;
    const key = [t.title, t.author, meta.type, meta.location, meta.page, body].join('\u0001');
    if (seen.has(key)) continue;   // Kindle 改过一次标注会留两条一样的
    seen.add(key);
    out.push(Object.assign({ title: t.title, author: t.author }, meta, { text: body }));
  }
  return out;
}

/** 按书分组，保持出现顺序。返回 [{title, author, items}] */
function groupByBook(entries) {
  const map = new Map();
  for (const e of entries) {
    const k = e.title + '\u0001' + e.author;
    if (!map.has(k)) map.set(k, { title: e.title, author: e.author, items: [] });
    map.get(k).items.push(e);
  }
  return Array.from(map.values());
}

const TYPE_NAME = { highlight: '标注', note: '笔记', bookmark: '书签' };

function toMarkdown(book) {
  const lines = ['# ' + book.title, ''];
  if (book.author) lines.push('作者：' + book.author, '');
  const n = book.items.filter((i) => i.type !== 'bookmark').length;
  lines.push('> 从 Kindle 的 My Clippings.txt 导出，共 ' + n + ' 条标注 / 笔记', '');
  book.items.forEach((e, i) => {
    const where = [e.page ? '第 ' + e.page + ' 页' : '', e.location ? '位置 ' + e.location : ''].filter(Boolean).join(' · ');
    lines.push('### ' + (i + 1) + '. ' + TYPE_NAME[e.type] + (where ? ' · ' + where : '') + (e.time ? ' · ' + e.time : ''), '');
    if (e.type === 'note') lines.push('**笔记**：' + e.text.replace(/\n+/g, ' '), '');
    else if (e.text) { for (const l of e.text.split('\n')) lines.push('> ' + l.trim()); lines.push(''); }
    lines.push('---', '');
  });
  return lines.join('\n');
}

/** 文件名里不能有的字符换掉，太长截断 */
function mdFileName(title) {
  const s = String(title || '未命名书籍').replace(/[\\/:*?"<>|\x00-\x1f]/g, '_').replace(/\s+/g, ' ').trim().slice(0, 80);
  return (s || '未命名书籍') + '.md';
}

/** 整份文件 → [{name, content, title, count}]（同名文件自动加 -2） */
function exportAll(text) {
  const books = groupByBook(parse(text));
  const used = new Set();
  return books.map((b) => {
    let name = mdFileName(b.title), i = 2;
    while (used.has(name.toLowerCase())) name = mdFileName(b.title).replace(/\.md$/, '-' + (i++) + '.md');
    used.add(name.toLowerCase());
    return { name, content: toMarkdown(b), title: b.title, author: b.author, count: b.items.length };
  });
}

module.exports = { parse, parseMeta, splitTitle, groupByBook, toMarkdown, mdFileName, exportAll };
