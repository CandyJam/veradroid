'use strict';
// 插线后能做的事：读机型和空间、一键安装、传书、阅读进度、收集日志。只依赖 device.js 的统一接口。
const fs = require('fs');
const path = require('path');
const https = require('https');
const http = require('http');
const AdmZip = require('adm-zip');
const models = require('./models');
const jailbreak = require('./jailbreak');
const { tmpFile, cleanTmp, safeName } = require('./device');

const BOOK_EXT = /\.(epub|mobi|azw|azw3|azw4|kfx|kfx-zip|pdf|txt|prc|pdb|doc|docx|rtf|htm|html|cbz|cbr|fb2|umd)$/i;

// ------------------------------------------------------------------ 网络
function fetchBuf(url, onProgress, redirects) {
  return new Promise((resolve, reject) => {
    const mod = url.startsWith('https:') ? https : http;
    const req = mod.get(url, { headers: { 'User-Agent': 'VeraDroid-PC/0.3' }, timeout: 30000 }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location && (redirects || 0) < 5) {
        res.resume();
        return resolve(fetchBuf(new URL(res.headers.location, url).toString(), onProgress, (redirects || 0) + 1));
      }
      if (res.statusCode !== 200) { res.resume(); return reject(new Error('下载失败（HTTP ' + res.statusCode + '）')); }
      const total = +res.headers['content-length'] || 0;
      const chunks = []; let got = 0;
      res.on('data', (c) => { chunks.push(c); got += c.length; if (onProgress) onProgress(got, total); });
      res.on('end', () => resolve(Buffer.concat(chunks)));
      res.on('error', reject);
    });
    req.on('timeout', () => req.destroy(new Error('连不上官网（超时），请检查电脑网络')));
    req.on('error', (e) => reject(new Error('连不上官网：' + e.message)));
  });
}
async function fetchJson(url) { return JSON.parse((await fetchBuf(url)).toString('utf8')); }

// ------------------------------------------------------------------ 信息
async function readText(dev, rel, max) {
  try {
    const b = await dev.readFile(rel);
    return b ? b.toString('utf8').slice(0, max || 4096).trim() : '';
  } catch (_) { return ''; }
}

/** 汇总：机型、空间、是否装了 VeraDroid / Mini、固件 */
const INFO_FILES = ['veradroid/version', 'veradroid/model', 'system/version.txt', 'documents/.vdsync/progress.json'];
/** 首页要读的东西。Windows MTP 一次 PowerShell 读完（dev.gather），其它照常一项项读 */
async function gather(dev) {
  if (typeof dev.gather === 'function') {
    // 一次读完（Windows）；这条新路出错时退回老办法逐个读，至少不比以前差
    try { return await dev.gather(INFO_FILES); } catch (e) { if (e && (e.code === 'aborted' || /aborted/.test(String(e.message || e)))) throw e; }
  }
  const root = (await dev.list('')) || [];
  const docs = await dev.list('documents');
  const files = {};
  const has = (n) => root.some((i) => i.name.toLowerCase() === n);
  for (const f of INFO_FILES) {
    if (f.startsWith('veradroid/') && !has('veradroid')) continue;
    try { const b = await dev.readFile(f); if (b) files[f] = b; } catch (_) { }
  }
  return { root, docs, files, space: await dev.space() };
}
/** 读不出来（太慢 / 出错）时的最少信息：只靠序列号和设备名认机型 */
function minimalInfo(det, why) {
  let model = models.fromSerial(det.serial), from = model ? 'serial' : '';
  if (!model && det.mtpModel) { model = models.fromName(det.mtpModel); if (model) from = 'name'; }
  return { mode: det.mode, serialCode: models.codeOf(det.serial), label: det.label, model, modelFrom: from, full: null, mini: null,
    scripts: [], space: null, partial: true, partialWhy: why || '', jb: { veradroid: false, jailbroken: false, signs: [], jbBooks: [], fillers: [] } };
}

async function info(det) {
  const dev = det.device;
  const g = await gather(dev);
  const root = g.root || [];
  const text = (f, max) => (g.files[f] ? g.files[f].toString('utf8').slice(0, max).trim() : '');
  const has = (n) => root.find((i) => i.name.toLowerCase() === n.toLowerCase());
  const out = { mode: det.mode, serialCode: models.codeOf(det.serial), label: det.label };
  let model = models.fromSerial(det.serial);
  out.modelFrom = model ? 'serial' : '';

  const full = has('veradroid');
  const mini = has('veradroid-mini');
  out.full = full ? { installed: true } : null;
  out.mini = mini ? { installed: true } : null;
  if (full) {
    out.full.version = text('veradroid/version', 64).split(/\s/)[0] || '';
    const m = text('veradroid/model', 64);
    if (!model && m) { model = models.fromId(m); if (model) out.modelFrom = 'veradroid'; }
  }
  if (!model) {
    let p = null; try { p = g.files['documents/.vdsync/progress.json'] ? JSON.parse(g.files['documents/.vdsync/progress.json'].toString('utf8')) : null; } catch (_) { }
    if (p && p.device) { model = models.fromId(p.device); if (model) out.modelFrom = 'progress'; }
  }
  if (!model && det.mtpModel) { model = models.fromName(det.mtpModel); if (model) out.modelFrom = 'name'; }
  out.model = model;
  const ver = text('system/version.txt', 200);
  if (ver) out.firmware = ver.split('\n')[0];
  // 文档里的 VeraDroid 入口脚本（装过的痕迹）
  const docs = g.docs || [];
  out.scripts = docs.filter((i) => !i.folder && /^veradroid.*\.sh$/i.test(i.name)).map((i) => i.name);
  if (!full && !mini && out.scripts.some((n) => /launch/i.test(n))) out.full = { installed: true, version: '' };
  out.space = g.space;
  out.extensions = !!has('extensions');
  // 越狱向导用：固件号、像不像已经越狱
  out.firmwareVersion = jailbreak.parseFirmware(out.firmware || '');
  out.jb = jailbreak.detectState(root, docs, out);
  return out;
}

/** 官网上的最新版本号 */
async function latest(family, variant) {
  const p = models.plan(family, variant);
  if (!p) return '';
  try {
    const j = await fetchJson(p.latest);
    return variant === 'mini' ? (j.build || j.version || '') : (j.version || '');
  } catch (_) { return ''; }
}

// ------------------------------------------------------------------ 安装
/**
 * 一键安装 / 更新：从官网下载对应机型的脚本包，取出安装脚本写进 documents。
 * 返回 { tapName, twoTap, script, minutes }
 */
async function install(dev, family, variant, onStep, opts) {
  const p = models.plan(family, variant);
  if (!p) throw new Error('这个机型还没有安装方案');
  const step = (t, pct) => { if (onStep) onStep(t, pct); };
  step('正在从官网下载安装脚本…', 5);
  const zipBuf = await fetchBuf(p.zip + '?pc=' + Date.now(), (got, total) => total && step('正在下载…', 5 + Math.round(40 * got / total)));
  let zip;
  try { zip = new AdmZip(zipBuf); } catch (_) { throw new Error('下载到的安装包不完整，请重试'); }
  const ent = zip.getEntries().find((e) => path.basename(e.entryName) === p.script);
  if (!ent) throw new Error('安装包里没有 ' + p.script + '（官网可能更新了文件名，请更新本工具）');
  const data = ent.getData();
  const head = data.slice(0, 400).toString('utf8');
  if (!/^#!/.test(head)) throw new Error('安装脚本内容不对，请重试');
  const nm = head.match(/^# Name:\s*(.+)$/m);
  const tapName = nm ? nm[1].trim() : p.tapName;

  const space = await dev.space();
  // 已经装过（覆盖更新）只要留出下载新系统的地方；全新安装按官网要求
  const needMB = opts && opts.installed ? 400 : p.needFreeMB;
  if (space && space.free != null && space.free < needMB * 1048576) {
    throw new Error('Kindle 剩余空间只有 ' + fmtSize(space.free) + '，至少要 ' + (needMB >= 1024 ? (needMB / 1024).toFixed(1) + ' GB' : needMB + ' MB') + '。请先删掉一些书再装。');
  }
  step('正在写入 Kindle…', 60);
  const t = tmpFile(p.script);
  try {
    fs.writeFileSync(t, data);
    await dev.putFile(t, 'documents', p.script, (s, tot) => tot && step('正在写入 Kindle…', 60 + Math.round(35 * s / tot)));
  } finally { cleanTmp(t); }
  step('核对…', 97);
  const back = await dev.readFile('documents/' + p.script);
  if (!back || !back.equals(data)) throw new Error('写进去的文件核对不一致，请拔插数据线后重试');
  step('完成', 100);
  return { tapName, twoTap: !!p.twoTap, script: p.script, minutes: p.minutes, variant, family };
}

// ------------------------------------------------------------------ 卸载 / KUAL 插件（2026-12-17）
// 卸载：把卸载入口放进 documents，用户在书库里点它（点两次：第一次只说明，10 秒后、2 分钟内再点一次才卸）。
// 先用 Kindle 上已经有的那份（和装的版本配套，不用联网），没有才从官网取。以前电脑助手没有卸载，只能自己翻目录找脚本。
const UNINSTALL = {
  full: { script: 'VeraDroid-Uninstall.sh', onDevice: ['veradroid/VeraDroid-Uninstall.sh'], tapName: 'VeraDroid 卸载' },
  mini: { script: 'VeraDroid-Mini-Uninstall.sh', onDevice: ['veradroid-mini/entries/VeraDroid-Mini-Uninstall.sh'], url: models.SITE + '/static/VeraDroid-Mini-Uninstall.sh', tapName: 'VeraDroid Mini 卸载' },
};
async function uninstallScript(dev, family, variant, get) {
  const u = UNINSTALL[variant === 'mini' ? 'mini' : 'full'];
  for (const rel of u.onDevice) {
    const b = await dev.readFile(rel).catch(() => null);
    if (b && /^#!/.test(b.slice(0, 2).toString())) return { data: b, from: 'kindle' };
  }
  if (u.url) return { data: await get(u.url + '?pc=' + Date.now()), from: 'site' };
  // 完整版：官网安装包里带着同名的卸载入口
  const p = models.plan(family || 'pw6', 'full');
  if (!p) throw new Error('这个机型还没有卸载方案');
  let zip;
  try { zip = new AdmZip(await get(p.zip + '?pc=' + Date.now())); } catch (_) { throw new Error('从官网下载卸载脚本失败，请检查电脑网络后重试'); }
  const ent = zip.getEntries().find((e) => path.basename(e.entryName) === u.script);
  if (!ent) throw new Error('官网安装包里没有 ' + u.script + '，请更新电脑助手');
  return { data: ent.getData(), from: 'site' };
}
async function prepareUninstall(dev, family, variant, opts) {
  const u = UNINSTALL[variant === 'mini' ? 'mini' : 'full'];
  const get = (opts && opts.fetch) || fetchBuf;
  const { data, from } = await uninstallScript(dev, family, variant, get);
  const head = data.slice(0, 400).toString('utf8');
  if (!/^#!/.test(head)) throw new Error('卸载脚本内容不对，请重试');
  const nm = head.match(/^# Name:\s*(.+)$/m);
  const t = tmpFile(u.script);
  try { fs.writeFileSync(t, data); await dev.putFile(t, 'documents', u.script); } finally { cleanTmp(t); }
  const back = await dev.readFile('documents/' + u.script);
  if (!back || !back.equals(data)) throw new Error('写进去的文件核对不一致，请拔插数据线后重试');
  return { tapName: nm ? nm[1].trim() : u.tapName, script: u.script, from, variant };
}

// KUAL 菜单插件：VeraDroid（启动 / 停止 / 回到上一版 / 卸载）+ 管理器（检查更新 / 上传诊断日志 / 彻底卸载……）。
// 只在 Kindle 根目录有 extensions 文件夹（装了 KUAL）时写；zip 里的路径去掉开头的 extensions/，统一写到 extensions/ 下。
const KUAL_ZIPS = {
  full: ['/static/veradroid-kual.zip', '/static/veradroid-manager-kual.zip'],
  mini: ['/static/VeraDroid-Mini-KUAL.zip', '/static/veradroid-mini-manager-kual.zip'],
};
function kualEntries(zipBuf) {
  let zip;
  try { zip = new AdmZip(zipBuf); } catch (_) { throw new Error('下载到的 KUAL 插件包不完整，请重试'); }
  const out = [];
  for (const e of zip.getEntries()) {
    if (e.isDirectory) continue;
    const rel = e.entryName.replace(/\\/g, '/').replace(/^extensions\//, '');
    const parts = rel.split('/');
    if (!rel || rel.startsWith('/') || parts.some((x) => x === '..' || x === '') || parts.length < 2) throw new Error('KUAL 插件包里有不对的路径：' + e.entryName);
    out.push({ rel, data: e.getData() });
  }
  if (!out.length) throw new Error('KUAL 插件包是空的');
  return out;
}
async function installKual(dev, variant, onStep, opts) {
  const get = (opts && opts.fetch) || fetchBuf;
  const root = (await dev.list('')) || [];
  const ext = root.find((i) => i.folder && i.name.toLowerCase() === 'extensions');
  if (!ext) {
    const e = new Error('Kindle 上没有 extensions 文件夹，说明还没装 KUAL：先按越狱教程装好 KUAL（越狱向导最后一步会装），再来装菜单插件');
    e.noKual = true;
    throw e;
  }
  const files = [];
  const urls = KUAL_ZIPS[variant === 'mini' ? 'mini' : 'full'];
  for (let i = 0; i < urls.length; i++) {
    if (onStep) onStep('正在从官网下载 KUAL 插件…', 5 + i * 20);
    files.push(...kualEntries(await get(models.SITE + urls[i] + '?pc=' + Date.now())));
  }
  const dirs = new Set();
  const plugins = new Set();
  for (let i = 0; i < files.length; i++) {
    const f = files[i];
    const d = f.rel.split('/'); const name = d.pop();
    plugins.add(d[0]);
    const dir = ext.name + '/' + d.join('/');
    if (!dirs.has(dir)) { await dev.mkdirp(dir); dirs.add(dir); }
    const t = tmpFile(name);
    try { fs.writeFileSync(t, f.data); await dev.putFile(t, dir, name); } finally { cleanTmp(t); }
    if (onStep) onStep('正在写入 Kindle…', 50 + Math.round(45 * (i + 1) / files.length));
  }
  if (onStep) onStep('完成', 100);
  return { plugins: Array.from(plugins), files: files.length, variant };
}

// ------------------------------------------------------------------ 书
async function listBooks(dev) {
  const items = (await dev.list('documents')) || [];
  const books = [];
  for (const i of items) {
    if (i.name.startsWith('.')) continue;
    if (i.folder) {
      if (/\.sdr$/i.test(i.name) || /^(dictionaries|My Clippings)$/i.test(i.name)) continue;
      books.push({ name: i.name, folder: true, size: 0, mtime: i.mtime });
    } else if (BOOK_EXT.test(i.name) && !/_crash_/.test(i.name)) {
      books.push({ name: i.name, folder: false, size: i.size, mtime: i.mtime });
    }
  }
  books.sort((a, b) => (b.mtime || 0) - (a.mtime || 0));
  return books;
}

async function addBook(dev, local, onProgress) {
  const name = safeName(path.basename(local));
  const size = fs.statSync(local).size;
  const space = await dev.space();
  if (space && space.free != null && size + 50 * 1048576 > space.free) throw new Error('Kindle 空间不够：这本书 ' + fmtSize(size) + '，只剩 ' + fmtSize(space.free));
  await dev.putFile(local, 'documents', name, onProgress);
  // 读回大小核对（MTP 上复制是异步的，确认真的传完了）
  const back = ((await dev.list('documents')) || []).find((i) => i.name === name);
  if (!back) throw new Error('传完后在 Kindle 上没找到这个文件');
  if (back.size && back.size !== size) throw new Error('传输不完整（' + fmtSize(back.size) + ' / ' + fmtSize(size) + '），请重试');
  return name;
}

async function deleteBook(dev, name) {
  if (!name || /[\\/]/.test(name) || name.startsWith('.')) throw new Error('名字不对');
  if (/\.sh$/i.test(name)) throw new Error('这里不能删脚本');
  await dev.remove('documents/' + name);
  // Kindle 给每本书建的 .sdr 文件夹（阅读位置、笔记）一起删
  const base = name.replace(/\.[^.]+$/, '');
  const items = (await dev.list('documents')) || [];
  const sdr = items.find((i) => i.folder && i.name === base + '.sdr');
  if (sdr) await dev.remove('documents/' + sdr.name);
}

// ------------------------------------------------------------------ 阅读进度（docs/progress-sync.md）
async function readProgressRaw(dev) {
  try {
    const b = await dev.readFile('documents/.vdsync/progress.json');
    if (!b || b.length > 1048576) return null;
    const j = JSON.parse(b.toString('utf8'));
    return j && Array.isArray(j.books) ? j : null;
  } catch (_) { return null; }
}

async function readProgress(dev) {
  const j = await readProgressRaw(dev);
  if (!j) return null;
  const books = j.books.filter((b) => b && b.key).map((b) => ({
    key: String(b.key), title: String(b.title || b.name || ''), name: String(b.name || ''),
    percent: typeof b.percent === 'number' ? b.percent : null,
    chapter: b.chapter, offset: b.offset, chapterTitle: String(b.chapterTitle || ''),
    snippet: String(b.snippet || ''), ts: +b.ts || 0, size: b.size,
  }));
  books.sort((a, b) => b.ts - a.ts);
  return { v: j.v, device: j.device || '', updated: +j.updated || 0, books, raw: j };
}

function csvCell(v) {
  const s = v == null ? '' : String(v);
  return /[",\n\r]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s;
}
function progressCsv(p) {
  const rows = [['书名', '文件名', '进度(%)', '章节', '读到这里', '时间', 'key']];
  for (const b of p.books) {
    rows.push([b.title, b.name, b.percent == null ? '' : (b.percent * 100).toFixed(1), b.chapterTitle, b.snippet,
      b.ts ? new Date(b.ts).toLocaleString('zh-CN', { hour12: false }) : '', b.key]);
  }
  return '﻿' + rows.map((r) => r.map(csvCell).join(',')).join('\r\n') + '\r\n';
}

/** 把备份的进度（或其中几本）写进 inbox，VeraHome 打开对应的书时会跳过去 */
async function pushProgress(dev, books) {
  const list = (books || []).filter((b) => b && b.key && b.ts && (typeof b.percent === 'number' || b.snippet));
  if (!list.length) throw new Error('没有可用的进度');
  const ts = Date.now();
  // 阅读器只认比本机上次阅读更新的进度：用户主动恢复的要算“现在”的，否则备份里的旧时间会被忽略
  const fresh = list.map((b) => Object.assign({}, b, { ts }));
  const body = { v: 1, source: 'pc', device: 'VeraDroid 电脑助手', updated: ts, books: fresh };
  await dev.mkdirp('documents/.vdsync/inbox');
  await dev.writeFile('documents/.vdsync/inbox/pc-' + ts + '.json', Buffer.from(JSON.stringify(body), 'utf8'));
  return list.length;
}

// ------------------------------------------------------------------ 日志
const LOG_DIRS = ['veradroid/logs', 'veradroid-mini/logs', 'veradroid/survey'];
const LOG_FILES = ['veradroid/TEST-RESULT.txt', 'veradroid/version', 'veradroid/model', 'veradroid/channel', 'veradroid/image-class',
  'veradroid-diag-report.txt', 'veradroid-mini-diag-report.txt', 'veradroid/ssh/status.txt', 'system/version.txt'];
const LOG_MAX_FILE = 8 << 20, LOG_MAX_TOTAL = 40 << 20;

/** 收集 VeraDroid 的安装 / 运行日志打成 zip（不含书和书名；只拿日志目录和几个状态文件） */
async function collectLogs(det, kinfo, outPath, appVersion, onStep) {
  const dev = det.device;
  const zip = new AdmZip();
  let total = 0, count = 0;
  const step = (t) => { if (onStep) onStep(t); };
  const take = async (rel, size) => {
    if (size > LOG_MAX_FILE || total + size > LOG_MAX_TOTAL) return;
    step('正在读取 ' + rel);
    const b = await dev.readFile(rel).catch(() => null);
    if (!b) return;
    zip.addFile(rel, b);
    total += b.length; count++;
  };
  const walk = async (dir, depth) => {
    const items = await dev.list(dir).catch(() => null);
    if (!items) return;
    for (const i of items) {
      const rel = dir + '/' + i.name;
      if (i.folder) { if (depth < 2) await walk(rel, depth + 1); }
      else if (/\.(log|txt|old|\d|conf)$|^[a-z0-9_.-]+$/i.test(i.name) && !/(key|passw|cookie|token|wpa|keyring)/i.test(i.name)) await take(rel, i.size || 0);
    }
  };
  for (const d of LOG_DIRS) await walk(d, 0);
  for (const f of LOG_FILES) {
    const parts = f.split('/'); const name = parts.pop();
    const items = await dev.list(parts.join('/')).catch(() => null);
    const it = items && items.find((i) => i.name === name && !i.folder);
    if (it) await take(f, it.size || 0);
  }
  const docs = (await dev.list('documents').catch(() => null)) || [];
  const summary = [
    'VeraDroid 电脑助手 ' + appVersion + ' 收集的日志',
    '时间：' + new Date().toString(),
    '电脑：' + process.platform + ' ' + process.arch,
    '连接方式：' + (det.mode || ''),
    '机型：' + (kinfo && kinfo.model ? kinfo.model.name + '（' + kinfo.model.id + '）' : '未知') + '；序列号机型代码：' + (kinfo ? kinfo.serialCode : ''),
    '固件：' + (kinfo && kinfo.firmware || '未知'),
    '剩余空间：' + (kinfo && kinfo.space ? fmtSize(kinfo.space.free) + ' / ' + fmtSize(kinfo.space.total) : '未知'),
    '完整版：' + (kinfo && kinfo.full ? '已装 ' + (kinfo.full.version || '') : '没装') + '；Mini：' + (kinfo && kinfo.mini ? '已装' : '没装'),
    'documents 里的 VeraDroid 脚本：' + docs.filter((i) => /veradroid.*\.sh$/i.test(i.name)).map((i) => i.name + '(' + i.size + ')').join(', '),
    'documents 里 Kindle 崩溃记录个数：' + docs.filter((i) => /_crash_.*\.tgz$/.test(i.name)).length,
    '收集了 ' + count + ' 个文件，共 ' + fmtSize(total),
  ].join('\r\n');
  zip.addFile('说明.txt', Buffer.from('﻿' + summary + '\r\n', 'utf8'));
  zip.writeZip(outPath);
  return { count, total, path: outPath };
}

function fmtSize(n) {
  if (n == null || isNaN(n)) return '未知';
  if (n >= 1 << 30) return (n / (1 << 30)).toFixed(2) + ' GB';
  if (n >= 1 << 20) return (n / (1 << 20)).toFixed(1) + ' MB';
  if (n >= 1024) return Math.round(n / 1024) + ' KB';
  return n + ' B';
}

module.exports = {
  minimalInfo, gather, info, latest, install, prepareUninstall, installKual, kualEntries, listBooks, addBook, deleteBook, readProgress, progressCsv, pushProgress, collectLogs, fmtSize, fetchBuf, BOOK_EXT };
