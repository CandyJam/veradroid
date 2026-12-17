'use strict';
// StarDict 词典：读文件夹 / .zip / .tar.gz / .tgz / .tar.bz2，找出每本词典（同名 .ifo + .idx + .dict 或 .dict.dz），
// 校验、读出书名和词条数。VeraDroid 自带阅读器（VeraHome Dict.java）从 documents/dict（可再分一层子文件夹）加载。
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const MAX_TOTAL = 1536 << 20;   // 一次最多读 1.5 GB，防止把电脑内存吃光

// ------------------------------------------------------------------ tar
function octal(buf, off, len) {
  const s = buf.toString('latin1', off, off + len).replace(/\0.*$/, '').trim();
  if (!s) return 0;
  if (buf[off] & 0x80) { // GNU base-256（超大文件）
    let n = 0;
    for (let i = off + 1; i < off + len; i++) n = n * 256 + buf[i];
    return n;
  }
  return parseInt(s, 8) || 0;
}
function cstr(buf, off, len) {
  const end = buf.indexOf(0, off);
  return buf.toString('utf8', off, end < 0 || end > off + len ? off + len : end);
}

/** 解 tar（已经解压过的），返回 [{path, data}]，只要普通文件 */
function untar(buf) {
  const out = [];
  let off = 0, longName = null, paxPath = null;
  while (off + 512 <= buf.length) {
    const h = buf.subarray(off, off + 512);
    if (h.every((b) => b === 0)) break;
    let name = cstr(h, 0, 100);
    const size = octal(h, 124, 12);
    const type = String.fromCharCode(h[156] || 48);
    const magic = h.toString('latin1', 257, 262);
    if (magic === 'ustar') { const prefix = cstr(h, 345, 155); if (prefix) name = prefix + '/' + name; }
    const dataStart = off + 512;
    const data = buf.subarray(dataStart, dataStart + size);
    off = dataStart + Math.ceil(size / 512) * 512;
    if (type === 'L') { longName = cstr(data, 0, data.length); continue; }
    if (type === 'x') {
      const m = data.toString('utf8').match(/\d+ path=([^\n]*)\n/);
      if (m) paxPath = m[1];
      continue;
    }
    if (type === 'g') continue;
    if (longName) { name = longName; longName = null; }
    if (paxPath) { name = paxPath; paxPath = null; }
    if (type === '0' || type === '\0' || type === '7') out.push({ path: name.replace(/^\.\//, ''), data: Buffer.from(data) });
  }
  return out;
}

// ------------------------------------------------------------------ 读各种来源
function walkDir(dir, base, out, depth) {
  for (const n of fs.readdirSync(dir)) {
    if (n.startsWith('.')) continue;
    const full = path.join(dir, n);
    const st = fs.statSync(full);
    const rel = base ? base + '/' + n : n;
    if (st.isDirectory()) { if (depth < 4) walkDir(full, rel, out, depth + 1); }
    else if (/\.(ifo|idx|dict|dz|syn|gz)$/i.test(n)) out.push({ path: rel, data: fs.readFileSync(full) });
  }
  return out;
}

/** 本地路径（文件夹或压缩包）→ [{path, data}] */
function readSource(p) {
  const st = fs.statSync(p);
  if (st.isDirectory()) return walkDir(p, '', [], 0);
  if (st.size > MAX_TOTAL) throw new Error('文件太大（超过 1.5 GB）');
  const buf = fs.readFileSync(p);
  const low = p.toLowerCase();
  if (low.endsWith('.zip')) {
    const AdmZip = require('adm-zip');
    let z;
    try { z = new AdmZip(buf); } catch (_) { throw new Error('zip 打不开，可能下载不完整'); }
    return z.getEntries().filter((e) => !e.isDirectory).map((e) => ({ path: e.entryName.replace(/\\/g, '/'), data: e.getData() }));
  }
  if (/\.(tar\.gz|tgz)$/.test(low)) return untar(zlib.gunzipSync(buf, { maxOutputLength: MAX_TOTAL }));
  if (/\.(tar\.bz2|tbz2?)$/.test(low)) return untar(require('seek-bzip').decode(buf));
  if (low.endsWith('.tar')) return untar(buf);
  if (low.endsWith('.ifo')) return walkDir(path.dirname(p), '', [], 0);
  throw new Error('不认识的文件：请选词典文件夹、.zip、.tar.gz、.tgz 或 .tar.bz2');
}

// ------------------------------------------------------------------ 校验
function parseIfo(text) {
  const s = String(text || '').replace(/^﻿/, '').replace(/\r/g, '');
  const lines = s.split('\n');
  const kv = {};
  for (const l of lines.slice(1)) { const k = l.indexOf('='); if (k > 0) kv[l.slice(0, k).trim()] = l.slice(k + 1).trim(); }
  return {
    magic: /^StarDict's dict ifo file/.test(lines[0] || ''),
    version: kv.version || '', bookname: kv.bookname || '', wordcount: +kv.wordcount || 0,
    idxfilesize: +kv.idxfilesize || 0, synwordcount: +kv.synwordcount || 0, sametypesequence: kv.sametypesequence || '',
    idxoffsetbits: +kv.idxoffsetbits || 32, author: kv.author || '', description: kv.description || '',
  };
}

/**
 * 从文件列表里找出所有词典。
 * 返回 [{base, bookname, wordcount, ok, problems:[], files:[{name, data}], size}]
 */
function findDicts(entries) {
  const byPath = new Map();
  for (const e of entries) byPath.set(e.path.toLowerCase(), e);
  const dicts = [];
  for (const e of entries) {
    if (!/\.ifo$/i.test(e.path)) continue;
    if (/(^|\/)(__MACOSX|\.)/.test(e.path)) continue;
    const base = e.path.slice(0, -4);
    const get = (ext) => byPath.get((base + ext).toLowerCase());
    const info = parseIfo(e.data.toString('utf8'));
    const problems = [];
    const idx = get('.idx'), idxgz = get('.idx.gz'), dict = get('.dict'), dz = get('.dict.dz'), syn = get('.syn');
    if (!info.magic) problems.push('.ifo 文件头不对，不像 StarDict 词典');
    if (!idx) problems.push(idxgz ? '只有 .idx.gz，阅读器不认，请先解压成 .idx' : '缺少 .idx 文件');
    if (!dict && !dz) problems.push('缺少 .dict 或 .dict.dz 文件');
    if (idx && info.idxfilesize && idx.data.length !== info.idxfilesize) problems.push('.idx 大小和 .ifo 里写的不一致（文件可能不完整）');
    if (!info.wordcount) problems.push('.ifo 里没有词条数');
    const name = path.posix.basename(base);
    const files = [{ name: name + '.ifo', data: e.data }];
    if (idx) files.push({ name: name + '.idx', data: idx.data });
    if (dict) files.push({ name: name + '.dict', data: dict.data });
    else if (dz) files.push({ name: name + '.dict.dz', data: dz.data });
    if (syn) files.push({ name: name + '.syn', data: syn.data });
    dicts.push({
      base: name, bookname: info.bookname || name, wordcount: info.wordcount, ok: !problems.length, problems, files,
      size: files.reduce((a, f) => a + f.data.length, 0),
    });
  }
  return dicts;
}

/** 词典放进 documents/dict/<这个名字>/：去掉文件名里不能用的字符 */
function folderName(bookname) {
  const s = String(bookname || '词典').replace(/[\\/:*?"<>|\x00-\x1f]/g, '_').replace(/^\.+/, '').trim().slice(0, 60);
  return s || '词典';
}

module.exports = { untar, readSource, parseIfo, findDicts, folderName };
