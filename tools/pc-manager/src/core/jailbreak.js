'use strict';
// 一键越狱向导的逻辑（界面在 ui/app.js 的“一键越狱”页）。
//
// 事实来源：kindlemodding.org（2026-12-13 核对）。本工具不打包、不镜像任何越狱文件：越狱用的书都在运行时从官方地址下载，
// 并且把来源地址显示给用户。能自动做的只有“准备”（删 .bin 更新包、填满空间、把书放进 documents），越狱本身必须用户在 Kindle 上点。
//
//   SpiderCat  固件 5.16.3–5.19.5；K11（KT5/KT6）、PW5、PW6、Scribe 1/2、Colorsoft；PW4 / KT4 / Oasis 3 支持有限
//              一本书 spidercat.azw3 放进 documents → 剩 50–90 MB、根目录没有 *.bin / update.bin.tmp.partial、Wi-Fi 打开 → 打开这本书
//   Véra       每个机型支持的固件见 VERA_FW（抄自 kindlemodding.org/vera 下载页，2026-12-13；运行时会尝试从该页面刷新）
//              Font Calibration 书 + Véra 书（地址 = vera/books/<机型>-<固件>-jb.azw3，和下载页里的脚本一样拼），两本都能替用户放进 documents
//   Shadow     5.19.4–5.19.6（较新的 MTP 机型）；WinterBreak ≤5.18.0.2；Sanctuary 5.16.4–5.18.3；很老的 ≤5.6：只给说明和教程链接
//   Scribe 3 / Scribe Colorsoft：目前没有可用的越狱
const fs = require('fs');
const path = require('path');
const os = require('os');

const MB = 1048576;
const GUIDE = 'https://veradroid.wenjin.jp/guide/docs/jailbreak';

// Véra 每个机型能用的固件（models.js 的 id → 下载页里的机型代号和固件表）
let VERA_FW = {"kt5": {"code": "kt5", "fws": ["5.19.2.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1", "5.17.1.0.3", "5.17.1"]}, "kt6": {"code": "kt6", "fws": ["5.20.3", "5.20.2.0.1", "5.20.2", "5.20.1.0.2", "5.20.1", "5.19.6", "5.19.5", "5.19.4.0.1", "5.19.3.0.2", "5.19.3.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.1.5", "5.18.1", "5.17.1.0.4", "5.17.1.0.2"]}, "pw5": {"code": "pw5", "fws": ["5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1", "5.17.1.0.3", "5.17.1"]}, "pw6": {"code": "pw6", "fws": ["5.20.3", "5.20.2.0.1", "5.20.2", "5.20.1.0.2", "5.20.1", "5.19.6", "5.19.5", "5.19.4.0.1", "5.19.4", "5.19.3.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1", "5.17.1.0.4", "5.17.1.0.2"]}, "cs": {"code": "cs", "fws": ["5.20.3", "5.20.2.0.1", "5.20.2", "5.20.1.0.2", "5.20.1", "5.19.6", "5.19.5", "5.19.4.0.1", "5.19.4", "5.19.3.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1"]}, "ks": {"code": "ks", "fws": ["5.20.3", "5.20.2.0.1", "5.20.2", "5.20.1.0.2", "5.20.1", "5.19.6", "5.19.5", "5.19.4.0.1", "5.19.4", "5.19.3.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1", "5.17.3", "5.17.2", "5.17.1.0.1"]}, "ks2": {"code": "ks2", "fws": ["5.20.3", "5.20.2.0.1", "5.20.2", "5.20.1.0.2", "5.20.1", "5.19.6", "5.19.5", "5.19.4.0.1", "5.19.3.0.1", "5.19.2", "5.18.6", "5.18.5.0.1", "5.18.5", "5.18.4.0.1", "5.18.4", "5.18.3", "5.18.2", "5.18.1", "5.17.3"]}};
const VERA_PAGE = 'https://kindlemodding.org/vera/';

/** 从 kindlemodding.org/vera 的网页源码里取出“机型 → 固件表”（被注释掉的机型不算）。取不到返回 null */
function parseVeraPage(html) {
  const s = String(html || '');
  const i = s.indexOf('const resolutions'), j = s.indexOf('const result', i);
  if (i < 0 || j < 0) return null;
  const code2id = {}; for (const [id, v] of Object.entries(VERA_FW)) code2id[v.code] = id;
  const out = {}; let cur = null;
  for (const line of s.slice(i, j).split('\n')) {
    const t = line.trim();
    if (t.startsWith('//')) continue;
    const m = t.match(/^(\w+): \{/);
    if (m && m[1] !== 'firmwares') cur = m[1].toLowerCase();
    const f = t.match(/^'(\d+\.[\d.]+)',?$/);
    if (f && cur) (out[cur] = out[cur] || []).push(f[1]);
  }
  const res = {};
  for (const [code, fws] of Object.entries(out)) { const id = code2id[code] || code; res[id] = { code, fws }; }
  return Object.keys(res).length ? res : null;
}
function setVeraTable(t) { if (t && Object.keys(t).length) VERA_FW = t; }

/**
 * Véra 书：机型 + 固件 → { url, name, fw, exact }。固件不在表里但在表的范围内时，用比它旧的里面最近的一个（下载页也这样建议，但不保证成功）。
 * 不支持返回 null。
 */
function veraBook(modelId, fwText) {
  const e = VERA_FW[modelId]; const fw = parseFirmware(fwText);
  if (!e || !fw || !e.fws.length) return null;
  const sorted = e.fws.slice().sort((a, b) => cmpVer(b, a));
  let use = sorted.find((x) => cmpVer(x, fw) === 0);
  const exact = !!use;
  if (!use) {
    if (cmpVer(fw, sorted[0]) > 0 || cmpVer(fw, sorted[sorted.length - 1]) < 0) return null;
    use = sorted.find((x) => cmpVer(x, fw) < 0);
  }
  const name = (e.code + '-' + use + '-jb.azw3').toLowerCase();
  return { url: 'https://kindlemodding.org/vera/books/' + name, name, fw: use, exact, title: 'Véra（' + e.code.toUpperCase() + ' ' + use + '）' };
}
function veraMax() { let m = '0'; for (const v of Object.values(VERA_FW)) for (const f of v.fws) if (cmpVer(f, m) > 0) m = f; return m; }

const BOOKS = {
  spidercat: { url: 'https://kindlemodding.org/spidercat/spidercat.azw3', name: 'spidercat.azw3', title: 'SpiderCat' },
  fontcal: { url: 'https://kindlemodding.org/vera/books/fontcal.azw3', name: 'fontcal.azw3', title: 'Font Calibration（字体校准）' },
};

// 越狱用的机型分组（和 models.js 的机型 id 对应）
const JB_MODEL = {
  pw4: 'kpw4', kt4: 'k10', oa3: 'ko3',
  kt5: 'k11', kt6: 'k11', pw5: 'kpw5', pw6: 'kpw6', ks: 'scribe', ks2: 'scribe', cs: 'cs7',
  ks3: 'nojb', ksc: 'nojb',
  pw7: 'new', kt7: 'new',
};
const NEW_MTP = ['k11', 'kpw5', 'kpw6', 'scribe', 'cs7'];
const ALL_KNOWN = NEW_MTP.concat(['kpw4', 'k10', 'ko3', 'old']);

/**
 * auto：'full' = 准备 + 放书都能自动，用户只要点开书；'partial' = 还要用户在 Kindle 浏览器里下载一本书；'guide' = 只给教程。
 */
const METHODS = {
  spidercat: { id: 'spidercat', name: 'SpiderCat', auto: 'full', lo: '5.16.3', hi: '5.19.5', models: NEW_MTP.concat(['kpw4', 'k10', 'ko3']), limited: ['kpw4', 'k10', 'ko3'],
    book: 'spidercat', page: 'https://kindlemodding.org/jailbreaking/SpiderCat/' },
  vera: { id: 'vera', name: 'Véra', auto: 'full', lo: '5.17.1', hi: '5.20.3', models: NEW_MTP, table: true,
    book: 'fontcal', books: ['fontcal', 'vera'], page: 'https://kindlemodding.org/jailbreaking/Vera/', site: 'https://kindlemodding.org/vera' },
  shadow: { id: 'shadow', name: 'Shadow', auto: 'guide', lo: '5.19.4', hi: '5.19.6', models: NEW_MTP, page: 'https://kindlemodding.org/jailbreaking/Shadow/',
    desc: '适用于 5.19.4–5.19.6 的较新机型，步骤较多，请照教程手动操作。' },
  winterbreak: { id: 'winterbreak', name: 'WinterBreak', auto: 'guide', lo: '5.6.1', hi: '5.18.0.2', models: ALL_KNOWN, page: 'https://kindlemodding.org/jailbreaking/WinterBreak/',
    desc: '较老的固件（5.18.0.2 及以前）可用，需要在 Kindle 商店页面操作，请照教程手动做。' },
  sanctuary: { id: 'sanctuary', name: 'Sanctuary', auto: 'guide', lo: '5.16.4', hi: '5.18.3', models: ALL_KNOWN, page: 'https://kindlemodding.org/jailbreaking/Sanctuary/',
    desc: '固件 5.16.4–5.18.3 可用，请照教程手动做。' },
  legacy: { id: 'legacy', name: '老固件越狱', auto: 'guide', lo: '0', hi: '5.6', models: ALL_KNOWN, page: 'https://kindlemodding.org/jailbreaking/Legacy/index.html',
    desc: '5.6 及更老的固件有专门的老方法，请照教程手动做。' },
};
const ORDER = ['spidercat', 'vera', 'shadow', 'sanctuary', 'winterbreak', 'legacy'];

function jbModel(modelId) {
  if (!modelId) return '';
  return JB_MODEL[modelId] || 'old';
}

// ------------------------------------------------------------------ 固件号
/** 从 version.txt 的内容或用户输入里取固件号，如 "Kindle 5.16.2.1.1 (4182990002)" → "5.16.2.1.1"；取不到返回 '' */
function parseFirmware(text) {
  let s = String(text || '');
  // 全角数字 / 句点 → 半角（用户可能用中文输入法输入）
  s = s.replace(/[０-９]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0xFEE0)).replace(/[．。]/g, '.');
  const re = /(?:^|[^\d.])(\d{1,2})\.(\d{1,2})(?:\.(\d{1,3}))?(?:\.(\d{1,3}))?(?:\.(\d{1,3}))?(?![\d])/g;
  let m;
  while ((m = re.exec(' ' + s)) !== null) {
    const major = +m[1];
    if (major < 2 || major > 9) continue;         // Kindle 固件是 2.x–5.x（留点余量）
    if (m[3] === undefined && major === 5 && +m[2] < 1) continue;
    return m.slice(1).filter((x) => x !== undefined).map((x) => String(+x)).join('.');
  }
  return '';
}

function parts(v) { return String(v).split('.').map((x) => +x || 0); }
function cmpVer(a, b) {
  const x = parts(a), y = parts(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const d = (x[i] || 0) - (y[i] || 0);
    if (d) return d < 0 ? -1 : 1;
  }
  return 0;
}
/** lo ≤ fw ≤ hi；上限按前缀算（hi = 5.19.5 时 5.19.5.0.1 也算在内） */
function inRange(fw, lo, hi) {
  if (cmpVer(fw, lo) < 0) return false;
  const n = parts(hi).length;
  return cmpVer(parts(fw).slice(0, n).join('.'), hi) <= 0;
}

/**
 * 根据机型（models.js 的 id）和固件推荐越狱方法。
 * 返回 { kind, primary, options, reason, limited }
 *   kind: needModel / needFw / none / auto（有能自动准备的方法）/ guide（只能照教程）
 *   options: 适用的方法 id（推荐的在最前）
 */
function recommend(modelId, fwText) {
  const jm = jbModel(modelId);
  if (!jm) return { kind: 'needModel', options: [], reason: '先确定 Kindle 的机型。' };
  if (jm === 'nojb') return { kind: 'none', options: [], reason: 'Kindle Scribe 3 和 Scribe Colorsoft 目前还没有公开可用的越狱方法。如果你的机器以前已经越狱过，可以直接去安装。' };
  const fw = parseFirmware(fwText);
  if (!fw) return { kind: 'needFw', options: [], reason: '需要知道固件版本才能选越狱方法。' };
  if (jm === 'new') return { kind: 'none', options: [], fw, reason: '这款 Kindle 比较新，目前还没有确认可用的越狱方法。请关注官网越狱指南的更新。' };
  const ok = ORDER.filter((id) => METHODS[id].models.includes(jm) && (METHODS[id].table ? !!veraBook(modelId, fw) : inRange(fw, METHODS[id].lo, METHODS[id].hi)));
  if (!ok.length) {
    const top = veraMax(), newest = cmpVer(fw, top) > 0;
    return { kind: 'none', options: [], fw,
      reason: newest ? '固件 ' + fw + ' 比所有已知越狱方法支持的都新（目前最高到 ' + top + '），暂时没法越狱。请不要再升级，关注官网越狱指南。'
        : '没有找到适合这个机型和固件 ' + fw + ' 的越狱方法，请看官网越狱指南。' };
  }
  // 规则：≤5.19.5 优先 SpiderCat；5.19.6–5.20.2 用 Véra；Shadow（5.19.4–5.19.6）作为备选；ORDER 已按这个优先级排好
  const primary = ok[0];
  const vb = ok.includes('vera') ? veraBook(modelId, fw) : null;
  return { kind: METHODS[primary].auto === 'guide' ? 'guide' : 'auto', primary, options: ok, fw, vera: vb,
    limited: primary === 'spidercat' && METHODS.spidercat.limited.includes(jm) };
}

// ------------------------------------------------------------------ 准备工作（纯计算）
// settleMs：删 / 写完以后等一下再量剩余空间（macOS 挂载的 FAT 盘、MTP 报告的剩余空间会晚一点才更新）
const FILL = { target: 70 * MB, min: 50 * MB, max: 90 * MB, part: 1024 * MB, chunk: 8 * MB, settleMs: 1500 };
const FILLER_BASE = 'VeraDroid-越狱占位';
const FILLER_RE = /^VeraDroid-越狱占位(?:-(\d+))?\.dat$/;

/**
 * 要写多少占位数据：目标剩 70 MB；本来就不到 90 MB 就不写；不到 50 MB 要用户先删点东西。
 * 返回 { action: unknown | low | skip | fill, bytes, parts: [每个文件的大小], after }
 */
function fillerPlan(free) {
  if (free == null || isNaN(free) || free < 0) return { action: 'unknown', bytes: 0, parts: [] };
  if (free < FILL.min) return { action: 'low', bytes: 0, parts: [], after: free };
  if (free <= FILL.max) return { action: 'skip', bytes: 0, parts: [], after: free };
  const bytes = Math.floor((free - FILL.target) / MB) * MB;
  const ps = [];
  for (let left = bytes; left > 0; left -= FILL.part) ps.push(Math.min(FILL.part, left));
  return { action: 'fill', bytes, parts: ps, after: free - bytes };
}

function isJbBook(name) { return /^(spidercat|fontcal)\.azw3$/i.test(name) || /^vera.*\.azw3$/i.test(name) || /^[a-z0-9]+-\d+(\.\d+)+-jb\.azw3$/i.test(name); }
/** 越狱完成后删掉越狱用的书（只删认得出的那几本，连同 .sdr） */
async function removeJbBooks(dev) {
  const docs = (await dev.list('documents')) || [];
  const done = [];
  for (const i of docs) {
    const base = i.name.replace(/\.sdr$/i, '');
    if (isJbBook(i.folder && /\.sdr$/i.test(i.name) ? base + '.azw3' : i.name)) { await dev.remove('documents/' + i.name); done.push(i.name); }
  }
  return done;
}
function isFiller(name) { return FILLER_RE.test(String(name || '')); }
/** 占位文件的名字：第 1 个是 VeraDroid-越狱占位.dat，之后 -2、-3… */
function fillerName(i) { return FILLER_BASE + (i > 1 ? '-' + i : '') + '.dat'; }
function nextFillerNames(existing, count) {
  const used = new Set((existing || []).map((n) => String(n)));
  const out = [];
  for (let i = 1; out.length < count && i < 10000; i++) if (!used.has(fillerName(i))) out.push(fillerName(i));
  return out;
}

/** 根目录里会挡住越狱 / 会被当成系统更新的东西：*.bin 文件和 update.bin.tmp.partial（文件或文件夹） */
function binCleanupList(rootItems) {
  return (rootItems || []).filter((i) => {
    const n = String(i.name || '');
    if (n.toLowerCase() === 'update.bin.tmp.partial') return true;
    return !i.folder && /\.bin$/i.test(n);
  }).map((i) => ({ name: i.name, size: i.size || 0, folder: !!i.folder }));
}

// ------------------------------------------------------------------ 越狱 / VeraDroid 痕迹
const ROOT_SIGNS = [
  [/^extensions$/i, 'KUAL 扩展文件夹 extensions'],
  [/^(mkk|kmc|libkh)$/i, '越狱组件文件夹'],
  [/^(kpm|\.kpm)$/i, 'KPM 包管理器'],
  [/^koreader$/i, 'KOReader'],
  [/^mrpackages$/i, 'MRPI 安装器文件夹'],
  [/hotfix/i, 'hotfix 相关文件'],
  [/^(jb|jailbreak)(\.sh)?$/i, '越狱脚本'],
  [/^emergency\.sh$/i, '越狱自救脚本 emergency.sh'],
];
const DOC_SIGNS = [
  [/hotfix/i, 'hotfix 入口'],
  [/^kual.*\.azw2$/i, 'KUAL 启动器'],
  [/kpm/i, 'KPM 入口'],
];

/**
 * 根据 USB 能看到的文件判断：有没有 VeraDroid、像不像已经越狱。
 * 只是“看到了痕迹”，看不到不代表没越狱（新越狱方法不一定在 USB 存储里留下文件）。
 */
function detectState(rootItems, docsItems, kinfo) {
  const root = rootItems || [], docs = docsItems || [];
  const signs = [];
  const veradroid = !!(kinfo && (kinfo.full || kinfo.mini)) || root.some((i) => /^veradroid(-mini)?$/i.test(i.name));
  for (const i of root) {
    if (isFiller(i.name) || /\.azw3$/i.test(i.name) || /\.bin$/i.test(i.name) || /^update\.bin\.tmp\.partial$/i.test(i.name)) continue;
    const s = ROOT_SIGNS.find(([re]) => re.test(i.name));
    if (s) signs.push({ where: 'root', name: i.name, why: s[1] });
  }
  for (const i of docs) {
    if (/^veradroid/i.test(i.name) || /\.sdr$/i.test(i.name)) continue;
    const s = DOC_SIGNS.find(([re]) => re.test(i.name));
    if (s) signs.push({ where: 'documents', name: i.name, why: s[1] });
    else if (!i.folder && /\.sh$/i.test(i.name)) signs.push({ where: 'documents', name: i.name, why: '书库脚本入口（.sh）' });
  }
  const books = docs.filter((i) => isJbBook(i.name)).map((i) => i.name);
  const fillers = root.filter((i) => isFiller(i.name)).map((i) => ({ name: i.name, size: i.size || 0 }));
  return { veradroid, jailbroken: signs.length > 0, signs, jbBooks: books, fillers };
}

/**
 * 重启回来后比一比：before / after = { root: [名字], docs: [名字] }。
 * verdict: yes（出现了新的越狱痕迹）/ maybe（有越狱痕迹但以前就有，或者多了看不懂的东西）/ unknown（看不出来，要问用户）
 */
function judgeAfter(before, afterRootItems, afterDocsItems) {
  const st = detectState(afterRootItems, afterDocsItems, null);
  const had = new Set([].concat((before && before.root) || [], ((before && before.docs) || []).map((n) => 'documents/' + n)));
  const key = (s) => (s.where === 'root' ? s.name : 'documents/' + s.name);
  const fresh = st.signs.filter((s) => !had.has(key(s)));
  const ignore = (n) => isFiller(n) || /\.sdr$/i.test(n) || /^\./.test(n) || /\.(azw3|bin|partial)$/i.test(n) || /^(system|audible|fonts|voice|documents)$/i.test(n);
  const newRoot = (afterRootItems || []).map((i) => i.name).filter((n) => !had.has(n) && !ignore(n));
  let verdict = 'unknown';
  if (fresh.length) verdict = 'yes';
  else if (st.signs.length || newRoot.length) verdict = 'maybe';
  return { verdict, signs: st.signs, fresh, newRoot, bins: binCleanupList(afterRootItems), fillers: st.fillers };
}

// ------------------------------------------------------------------ 设备操作
async function freeNow(dev) {
  if (typeof dev.refresh === 'function') { try { await dev.refresh(); } catch (_) { } }
  const s = await dev.space();
  return s && s.free != null ? s.free : null;
}

/** 读向导需要的一切：根目录、documents、固件、空间 */
async function scan(dev, kinfo) {
  const root = (await dev.list('')) || [];
  const docs = (await dev.list('documents')) || [];
  let fwRaw = '';
  try { const b = await dev.readFile('system/version.txt'); if (b) fwRaw = b.toString('utf8').slice(0, 300).trim(); } catch (_) { }
  const free = await freeNow(dev);
  return {
    root: root.map((i) => ({ name: i.name, size: i.size, folder: !!i.folder })),
    docs: docs.map((i) => ({ name: i.name, size: i.size, folder: !!i.folder })),
    firmwareRaw: fwRaw.split('\n')[0] || '', firmware: parseFirmware(fwRaw),
    free, plan: fillerPlan(free), bins: binCleanupList(root), state: detectState(root, docs, kinfo),
  };
}

function cancelled(isCancelled) {
  if (isCancelled && isCancelled()) { const e = new Error('已取消'); e.cancelled = true; throw e; }
}

/** 写一个占位文件（全是 0）。U 盘直接分块写（可随时取消）；MTP 先在电脑上建一个稀疏的临时文件再整块传 */
async function writeFillerPart(dev, name, size, onProgress, isCancelled) {
  if (dev.kind === 'usb' && typeof dev.p === 'function') {
    const dest = dev.p(name);
    const fd = await fs.promises.open(dest + '.part', 'w');
    const zero = Buffer.alloc(FILL.chunk);
    let done = 0, ok = false;
    try {
      while (done < size) {
        if (isCancelled && isCancelled()) break;
        const n = Math.min(zero.length, size - done);
        await fd.write(zero, 0, n);
        done += n;
        if (onProgress) onProgress(done, size);
      }
      ok = done >= size;
    } finally {
      await fd.close();
      if (!ok) { try { await fs.promises.unlink(dest + '.part'); } catch (_) { } }
    }
    cancelled(isCancelled);
    await fs.promises.rename(dest + '.part', dest);
    if (dev.cleanAD) dev.cleanAD(dest + '.part'), dev.cleanAD(dest);
    return;
  }
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'vdjb-'));
  const local = path.join(d, name);
  try {
    const fd = fs.openSync(local, 'w');
    try { fs.ftruncateSync(fd, size); } finally { fs.closeSync(fd); }   // 稀疏文件：不真的占电脑硬盘（macOS / Linux）
    await dev.putFile(local, '', name, onProgress);
  } finally { try { fs.rmSync(d, { recursive: true, force: true }); } catch (_) { } }
}

/**
 * 填满空间到约 70 MB。最多调整 4 轮（文件系统开销会让实际剩余和算的不一样）。
 * onProgress({ t, written, total })；isCancelled() 返回 true 时尽快停（MTP 要等当前这一块传完）。
 */
async function fill(dev, onProgress, isCancelled) {
  let total = 0, written = 0;
  const say = (t) => { if (onProgress) onProgress({ t, written, total }); };
  for (let round = 0; round < 4; round++) {
    cancelled(isCancelled);
    if (round > 0 && FILL.settleMs) await new Promise((r) => setTimeout(r, FILL.settleMs));
    const free = await freeNow(dev);
    const plan = fillerPlan(free);
    const root = (await dev.list('')) || [];
    const mine = root.filter((i) => isFiller(i.name));
    if (plan.action === 'skip' || plan.action === 'unknown') return { free, plan };
    if (plan.action === 'low') {
      // 写多了（低于 50 MB）：删掉最后一个占位文件，下一轮重新算
      if (!mine.length) return { free, plan };
      mine.sort((a, b) => (+((a.name.match(FILLER_RE) || [])[1] || 1)) - (+((b.name.match(FILLER_RE) || [])[1] || 1)));
      const last = mine[mine.length - 1];
      say('剩余空间低于 50 MB，正在调小占位文件…');
      await dev.remove(last.name);
      written = Math.max(0, written - (last.size || 0));
      continue;
    }
    if (round === 0) total = plan.bytes; else total = written + plan.bytes;
    const names = nextFillerNames(root.map((i) => i.name), plan.parts.length);
    for (let k = 0; k < plan.parts.length; k++) {
      cancelled(isCancelled);
      const base = written;
      say('正在写入占位文件 ' + names[k] + '…');
      await writeFillerPart(dev, names[k], plan.parts[k], (s) => { written = base + s; say('正在写入占位文件 ' + names[k] + '…'); }, isCancelled);
      written = base + plan.parts[k];
    }
  }
  const free = await freeNow(dev);
  return { free, plan: fillerPlan(free) };
}

async function removeFillers(dev) {
  const root = (await dev.list('')) || [];
  const mine = root.filter((i) => isFiller(i.name));
  for (const i of mine) await dev.remove(i.name);
  return mine.map((i) => i.name);
}

/** 只删清单里的、并且确实是 *.bin / update.bin.tmp.partial 的东西 */
async function removeBins(dev, names) {
  const root = (await dev.list('')) || [];
  const allowed = new Set(binCleanupList(root).map((i) => i.name));
  const done = [];
  for (const n of names || []) {
    if (!allowed.has(n)) continue;
    await dev.remove(n);
    done.push(n);
  }
  return done;
}

/** 从官方地址下载越狱用的书并放进 documents。fetchBuf 由调用方传入（kindle.js 的下载函数） */
async function putBook(dev, bookId, fetchBuf, onProgress) {
  const b = typeof bookId === 'object' ? bookId : BOOKS[bookId];
  if (!b) throw new Error('不认识的书');
  let buf;
  try {
    buf = await fetchBuf(b.url + '?t=' + Date.now(), (got, tot) => onProgress && onProgress('正在从 ' + new URL(b.url).host + ' 下载 ' + b.name + '…', got, tot));
  } catch (e) {
    throw new Error('从官方地址下载 ' + b.name + ' 失败（' + e.message + '）。请检查电脑能不能上网，地址：' + b.url);
  }
  if (!buf || buf.length < 2048 || /^\s*</.test(buf.slice(0, 64).toString('latin1'))) throw new Error('下载到的 ' + b.name + ' 不对（可能是网页或被拦截了），地址：' + b.url);
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'vdjb-'));
  const local = path.join(d, b.name);
  try {
    fs.writeFileSync(local, buf);
    if (onProgress) onProgress('正在把 ' + b.name + ' 放进 Kindle 的 documents…', 0, buf.length);
    await dev.putFile(local, 'documents', b.name, (s, t) => onProgress && onProgress('正在把 ' + b.name + ' 放进 Kindle 的 documents…', s, t));
  } finally { try { fs.rmSync(d, { recursive: true, force: true }); } catch (_) { } }
  const back = ((await dev.list('documents')) || []).find((i) => i.name === b.name);
  if (!back) throw new Error('放进去以后在 Kindle 上没找到 ' + b.name + '，请重试');
  return { name: b.name, size: buf.length, url: b.url };
}

module.exports = {
  METHODS, BOOKS, GUIDE, FILL, MB, ORDER,
  jbModel, parseFirmware, cmpVer, inRange, recommend,
  fillerPlan, isFiller, fillerName, nextFillerNames, binCleanupList,
  detectState, judgeAfter,
  scan, fill, removeFillers, removeBins, putBook, freeNow, writeFillerPart,
  VERA_PAGE, parseVeraPage, setVeraTable, veraBook, veraMax, isJbBook, removeJbBooks,
};
