'use strict';
// 0.3 新功能里要读写 Kindle 的部分：体检、备份 / 恢复、屏保、字体、词典、应用排队、书库工具、笔记导出。
// 只用 device.js 的统一接口（list / readFile / writeFile / putFile / getFile / remove / mkdirp / rename / space），
// U 盘、Mac MTP、Windows MTP 都能用。纯逻辑在 health / backup / saver / stardict / encoding / clippings / booktools 里。
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { tmpFile, cleanTmp, safeName } = require('./device');
const health = require('./health');
const backup = require('./backup');
const stardict = require('./stardict');
const encoding = require('./encoding');
const clippings = require('./clippings');
const booktools = require('./booktools');
const jailbreak = require('./jailbreak');

const P = {
  apps: 'veradroid/apps',
  saver: 'veradroid/screensaver',
  saverMini: 'veradroid-mini/screensaver',
  vdFonts: 'veradroid/fonts',
  kFonts: 'fonts',
  dict: 'documents/dict',
  clippings: 'documents/My Clippings.txt',
  vdNotes: 'system/veradroid/data/media/0/VeraDroid/notes',
};

function join(a, b) { return a ? a + '/' + b : b; }
function split(rel) { const parts = String(rel).split('/'); const name = parts.pop(); return { dir: parts.join('/'), name }; }

/**
 * 递归列文件。返回 { files: [{path, name, size, mtime}], truncated }
 * limit = 最多列多少个文件夹（MTP 每列一次都要和设备通讯一次，大目录要设上限）
 */
async function walk(dev, dir, opt) {
  opt = opt || {};
  const depth = opt.depth == null ? 3 : opt.depth;
  const state = { calls: 0, limit: opt.limit || 100000, truncated: false };
  const files = [];
  const go = async (d, lvl) => {
    if (state.calls >= state.limit) { state.truncated = true; return; }
    state.calls++;
    const items = await dev.list(d).catch(() => null);
    if (!items) return;
    for (const i of items) {
      const rel = join(d, i.name);
      if (i.folder) {
        if (opt.skipDir && opt.skipDir(rel, i.name)) continue;
        if (lvl < depth) await go(rel, lvl + 1); else if (opt.countDeep) state.truncated = true;
      } else if (!opt.filter || opt.filter(rel, i.name)) files.push({ path: rel, name: i.name, size: i.size || 0, mtime: i.mtime || 0 });
    }
  };
  await go(dir, 0);
  return { files, truncated: state.truncated };
}

async function dirSize(dev, dir, opt) {
  const r = await walk(dev, dir, Object.assign({ depth: 12, countDeep: true }, opt));
  return { size: r.files.reduce((a, f) => a + f.size, 0), approx: r.truncated };
}

/** 临时文件 → Kindle（先建目录） */
async function putBuffer(dev, dir, name, buf) {
  const t = tmpFile(safeName(name));
  try { fs.writeFileSync(t, buf); await dev.mkdirp(dir); await dev.putFile(t, dir, name); } finally { cleanTmp(t); }
}

// ------------------------------------------------------------------ 1. 体检
async function healthScan(dev, kinfo, model, fetchJson, onStep) {
  const step = (t) => { if (onStep) onStep(t); };
  const mtp = dev.kind === 'mtp';
  step('正在看根目录…');
  const rootItems = (await dev.list('')) || [];
  if (dev.refresh) { try { await dev.refresh(); } catch (_) { } }
  const space = await dev.space();
  const lim = mtp ? 120 : 3000;
  step('正在统计书占的空间…');
  const books = await dirSize(dev, 'documents', { limit: lim });
  step('正在统计 VeraDroid 程序占的空间…');
  const vd = await dirSize(dev, 'veradroid', { limit: lim, skipDir: (rel) => rel === 'veradroid/backup' });
  const bk = await dirSize(dev, 'veradroid/backup', { limit: 20 });
  step('正在统计 VeraDroid 数据占的空间（文件多，可能要一会儿）…');
  const data = await dirSize(dev, 'system/veradroid', { limit: mtp ? 60 : 4000 });
  let latest = '', latestError = false;
  if (kinfo && kinfo.full && model) {
    step('正在查官网最新版本…');
    latestError = true;
    for (const u of health.latestUrls(model.family)) {
      try { const j = await fetchJson(u); if (j && j.version) { latest = String(j.version); latestError = false; break; } } catch (_) { }
    }
  }
  let launch = null;
  if (kinfo && kinfo.full) {
    step('正在看书库里的“VeraDroid 启动”入口…');
    launch = await launchState(dev);
  }
  const items = health.judge({
    space, firmware: kinfo && kinfo.firmware, model, vd: kinfo && kinfo.full, mini: !!(kinfo && kinfo.mini), latest, latestError, rootItems, launch,
    sizes: { books: books.size, vdprog: vd.size, backups: bk.size, vddata: data.size },
    approx: { books: books.approx, vdprog: vd.approx, backups: bk.approx, vddata: data.approx },
  });
  return { items, junk: health.rootJunk(rootItems), at: Date.now() };
}

// 书库入口（#40：书库里的“VeraDroid 启动”不见了）：入口是 documents/VeraDroid.sh（老版本叫“VeraDroid 启动.sh”），
// 程序目录里有一份备用的 veradroid/VeraDroid-Launch.sh。入口两个名字都没有、备用的在：能一键写回。
const LAUNCH = 'documents/VeraDroid.sh', LAUNCH_OLD = 'documents/VeraDroid 启动.sh', LAUNCH_SRC = 'veradroid/VeraDroid-Launch.sh';
async function launchState(dev) {
  try {
    const has = (await dev.exists(LAUNCH)) || (await dev.exists(LAUNCH_OLD));
    return { ok: has, canFix: !has && (await dev.exists(LAUNCH_SRC)) };
  } catch (_) { return null; }
}
/** 和安装器的 vd_launch_entry_sync 一样：标题改成“VeraDroid 启动”、加上 trap '' PIPE；documents 里已有同名文件时不覆盖 */
function launchFromBackup(src) {
  let s = String(src).replace(/\r\n/g, '\n');
  if (!/^# Name: /m.test(s) || !s.includes('/mnt/base-us/veradroid/boot/veradroid.sh')) throw new Error('程序目录里的备用入口不对，请在 Kindle 上重新安装或更新一次 VeraDroid');
  s = s.replace(/^# Name: .*$/m, '# Name: VeraDroid 启动');
  if (!s.includes("trap '' PIPE")) {
    const lines = s.split('\n'); const i = lines.findIndex((l) => !/^#/.test(l));
    lines.splice(i < 0 ? lines.length : i, 0, "trap '' PIPE"); s = lines.join('\n');
  }
  return Buffer.from(s, 'utf8');
}
async function fixLaunch(dev) {
  if ((await dev.exists(LAUNCH)) || (await dev.exists(LAUNCH_OLD))) return { already: true };
  const src = await dev.readFile(LAUNCH_SRC);
  if (!src) throw new Error('Kindle 上找不到 VeraDroid 的备用入口（veradroid/VeraDroid-Launch.sh），请在 Kindle 上重新安装一次');
  await dev.writeFile(LAUNCH, launchFromBackup(src));
  return { written: LAUNCH };
}

// ------------------------------------------------------------------ 2. 备份与恢复
/** 按勾选的分类列出要备份的文件 [{path, size, cat, mtime}] */
async function backupList(dev, cats) {
  const out = [];
  const seen = new Set();
  for (const c of cats) {
    for (const src of backup.SOURCES[c] || []) {
      let files = [];
      if (src.file) {
        const { dir, name } = split(src.file);
        const it = ((await dev.list(dir)) || []).find((i) => !i.folder && i.name === name);
        if (it) files = [{ path: src.file, name, size: it.size || 0, mtime: it.mtime }];
      } else {
        files = (await walk(dev, src.dir, { depth: src.depth, skipDir: (rel, n) => /\.sdr$/i.test(n) || (c === 'books' && (rel === P.dict || n.startsWith('.'))) })).files;
      }
      for (const f of files) {
        if (backup.categoryOf(f.path) !== c || seen.has(f.path)) continue;
        seen.add(f.path);
        out.push({ path: f.path, size: f.size, cat: c, mtime: f.mtime });
      }
    }
  }
  return out;
}

async function backupCreate(dev, files, outZip, meta, onStep, isCancelled) {
  const total = files.reduce((a, f) => a + f.size, 0);
  if (total > backup.ZIP_LIMIT) throw new Error('选的东西一共 ' + health.fmt(total) + '，超过 4 GB 了，请少选一些（比如书单独拷）');
  const zw = await new backup.ZipWriter(outZip).open();
  let done = 0;
  const failed = [];
  try {
    for (let i = 0; i < files.length; i++) {
      if (isCancelled && isCancelled()) { const e = new Error('已取消'); e.cancelled = true; throw e; }
      const f = files[i];
      if (onStep) onStep({ t: '正在复制 ' + f.path, i, n: files.length, done, total });
      const t = tmpFile(safeName(path.posix.basename(f.path)));
      try {
        await dev.getFile(f.path, t);
        await zw.addFile(f.path, t, f.mtime ? new Date(f.mtime * 1000) : null);
      } catch (e) {
        if (/4 GB/.test(e.message)) throw e;
        failed.push(f.path + '：' + e.message);
      } finally { cleanTmp(t); }
      done += f.size;
    }
    const ok = files.filter((f) => !failed.some((x) => x.startsWith(f.path + '：')));
    await zw.addBuffer('manifest.json', Buffer.from(JSON.stringify(backup.buildManifest(ok, meta), null, 1), 'utf8'));
    await zw.close();
  } catch (e) { await zw.abort(); throw e; }
  return { path: outZip, count: files.length - failed.length, failed, size: fs.statSync(outZip).size };
}

/** 打开备份：读 manifest，列内容，标出 Kindle 上已经有的同名文件 */
async function backupInspect(dev, zipPath) {
  const zr = await new backup.ZipReader(zipPath).open();
  try {
    const mf = await zr.read('manifest.json');
    if (!mf) throw new Error('这个 zip 里没有 manifest.json，不是 VeraDroid 助手做的备份');
    const manifest = backup.parseManifest(mf.toString('utf8'));
    const all = backup.planRestore(zr.entries, null, null);
    const existing = new Set();
    const dirs = Array.from(new Set(all.map((f) => split(f.path).dir)));
    for (const d of dirs) {
      const items = (await dev.list(d).catch(() => null)) || [];
      for (const i of items) if (!i.folder) existing.add(join(d, i.name).toLowerCase());
    }
    const files = backup.planRestore(zr.entries, existing, null);
    return { manifest: { created: manifest.created, model: manifest.model || '', app: manifest.app || '' }, files, summary: backup.summarize(files) };
  } finally { await zr.close(); }
}

/** items = [{path, overwrite}]：只写分类认得的路径；已存在且不覆盖的跳过 */
async function backupRestore(dev, zipPath, items, onStep) {
  const zr = await new backup.ZipReader(zipPath).open();
  const res = { written: [], skipped: [], failed: [] };
  try {
    const existingDirs = new Map();
    const exists = async (rel) => {
      const { dir, name } = split(rel);
      if (!existingDirs.has(dir)) existingDirs.set(dir, ((await dev.list(dir).catch(() => null)) || []).map((i) => i.name));
      return existingDirs.get(dir).includes(name);
    };
    for (let i = 0; i < items.length; i++) {
      const it = items[i];
      const e = zr.find(it.path);
      if (!e || !backup.categoryOf(it.path)) { res.failed.push(it.path + '：备份里没有或路径不对'); continue; }
      if (onStep) onStep({ t: '正在写回 ' + it.path, i, n: items.length });
      const { dir, name } = split(it.path);
      const had = await exists(it.path);
      if (had && !it.overwrite) { res.skipped.push(it.path); continue; }
      const t = tmpFile(safeName(name));
      try {
        await zr.extractTo(e, t);
        await dev.mkdirp(dir);
        if (had) await dev.remove(it.path);
        await dev.putFile(t, dir, name);
        res.written.push(it.path);
      } catch (er) { res.failed.push(it.path + '：' + er.message); } finally { cleanTmp(t); }
    }
  } finally { await zr.close(); }
  return res;
}

// ------------------------------------------------------------------ 3. 屏保
// 完整版读 veradroid/screensaver，Mini 读 veradroid-mini/screensaver（#335：以前一律写到完整版的文件夹，装 Mini 的机器换不了屏保）。
// 两个都装了就两个都写；都没认出来时按完整版。
function saverDirs(kinfo) {
  const d = [];
  if (kinfo && kinfo.full) d.push(P.saver);
  if (kinfo && kinfo.mini) d.push(P.saverMini);
  return d.length ? d : [P.saver];
}
async function saverList(dev, kinfo) {
  const seen = new Map();
  for (const dir of saverDirs(kinfo)) {
    const items = (await dev.list(dir)) || [];
    for (const i of items) {
      if (i.folder || i.name.startsWith('.') || !/\.(png|jpe?g|bmp|gif)$/i.test(i.name) || seen.has(i.name)) continue;
      seen.set(i.name, { name: i.name, path: join(dir, i.name), size: i.size, mtime: i.mtime });
    }
  }
  return [...seen.values()];
}
async function saverWrite(dev, name, png, kinfo) { for (const dir of saverDirs(kinfo)) await putBuffer(dev, dir, name, png); }
async function saverDelete(dev, names, kinfo) {
  const ok = [];
  for (const n of names || []) {
    if (!n || /[\\/]/.test(n) || n.startsWith('.')) continue;
    let done = false;
    for (const dir of saverDirs(kinfo)) {
      const f = join(dir, n);
      if (await dev.exists(f)) { await dev.remove(f); done = true; }
    }
    if (done) ok.push(n);
  }
  return ok;
}

// ------------------------------------------------------------------ 4. 字体
const FONT_RE = /\.(ttf|otf|ttc)$/i;
async function fontList(dev) {
  const out = [];
  for (const [where, dir] of [['vd', P.vdFonts], ['kindle', P.kFonts]]) {
    const r = await walk(dev, dir, { depth: 1, filter: (rel, n) => FONT_RE.test(n) && !n.startsWith('.') });
    for (const f of r.files) out.push(Object.assign({ where }, f));
  }
  return out;
}
async function fontAdd(dev, local, where) {
  const name = safeName(path.basename(local));
  if (!FONT_RE.test(name)) throw new Error('只支持 TTF / OTF / TTC 字体');
  const dir = where === 'kindle' ? P.kFonts : P.vdFonts;
  await dev.mkdirp(dir);
  await dev.putFile(local, dir, name);
  return join(dir, name);
}
function fontPathOk(rel) {
  const p = String(rel || '');
  return (p.startsWith(P.vdFonts + '/') || p.startsWith(P.kFonts + '/')) && FONT_RE.test(p) && !/(^|\/)\.\.?(\/|$)/.test(p);
}
async function fontDelete(dev, paths) {
  const ok = [];
  for (const p of paths || []) { if (!fontPathOk(p)) continue; await dev.remove(p); ok.push(p); }
  return ok;
}

// ------------------------------------------------------------------ 5. 词典
async function dictList(dev) {
  const r = await walk(dev, P.dict, { depth: 1, skipDir: (rel, n) => n.startsWith('.') });
  const files = r.files;
  const out = [];
  for (const f of files.filter((x) => /\.ifo$/i.test(x.name))) {
    const base = f.path.slice(0, -4);
    const sib = files.filter((x) => x.path.startsWith(base + '.'));
    let info = { bookname: '', wordcount: 0 };
    try { info = stardict.parseIfo(((await dev.readFile(f.path)) || Buffer.alloc(0)).toString('utf8')); } catch (_) { }
    const { dir } = split(f.path);
    const has = (ext) => sib.some((x) => x.path.toLowerCase() === (base + ext).toLowerCase());
    out.push({
      ifo: f.path, folder: dir !== P.dict ? dir : '', base, bookname: info.bookname || path.posix.basename(base), wordcount: info.wordcount,
      size: sib.reduce((a, x) => a + x.size, 0), ok: has('.idx') && (has('.dict') || has('.dict.dz')), files: sib.map((x) => x.path),
    });
  }
  return out;
}
/** dict = stardict.findDicts 的一项；放到 documents/dict/<文件夹>/ */
async function dictInstall(dev, dict, folder) {
  const dir = join(P.dict, stardict.folderName(folder || dict.bookname));
  await dev.mkdirp(dir);
  for (const f of dict.files) await putBuffer(dev, dir, f.name, f.data);
  return dir;
}
/** 删：在子文件夹里就删整个文件夹，直接放在 dict 里的只删这本的几个文件 */
async function dictDelete(dev, d) {
  if (d.folder) {
    if (!d.folder.startsWith(P.dict + '/') || d.folder.split('/').length !== 3 || /(^|\/)\.\.?(\/|$)/.test(d.folder)) throw new Error('路径不对');
    await dev.remove(d.folder);
    return [d.folder];
  }
  const ok = [];
  for (const p of d.files || []) {
    if (!p.startsWith(P.dict + '/') || p.split('/').length !== 3 || !/\.(ifo|idx|dict|dz|syn)$/i.test(p)) continue;
    await dev.remove(p); ok.push(p);
  }
  return ok;
}

// ------------------------------------------------------------------ 6. 应用排队
async function appList(dev) {
  const items = (await dev.list(P.apps)) || [];
  return items.filter((i) => !i.folder && /\.apk$/i.test(i.name)).map((i) => ({ name: i.name, size: i.size, mtime: i.mtime }));
}
async function appAdd(dev, local) {
  const name = safeName(path.basename(local));
  if (!/\.apk$/i.test(name)) throw new Error('不是 APK 文件');
  const head = Buffer.alloc(4);
  const fd = fs.openSync(local, 'r'); try { fs.readSync(fd, head, 0, 4, 0); } finally { fs.closeSync(fd); }
  if (head.readUInt32LE(0) !== 0x04034b50) throw new Error('这个 APK 文件坏了（不是 zip 格式），可能没下载完整');
  const root = (await dev.list('')) || [];
  if (!root.some((i) => i.folder && i.name === 'veradroid')) throw new Error('这台 Kindle 还没装 VeraDroid 完整版，装好以后再放应用');
  await dev.mkdirp(P.apps);
  await dev.putFile(local, P.apps, name);
  return name;
}
async function appCancel(dev, names) {
  const ok = [];
  for (const n of names || []) { if (!/\.apk$/i.test(n) || /[\\/]/.test(n)) continue; await dev.remove(join(P.apps, n)); ok.push(n); }
  return ok;
}

// ------------------------------------------------------------------ 7. 书库工具
async function library(dev) {
  const r = await walk(dev, 'documents', {
    depth: 3,
    skipDir: (rel, n) => n.startsWith('.') || /\.sdr$/i.test(n) || rel === P.dict,
    filter: (rel, n) => backup.categoryOf(rel) === 'books',
  });
  return r.files;
}
async function hashBooks(dev, paths, onStep) {
  const out = {};
  for (let i = 0; i < paths.length; i++) {
    if (onStep) onStep({ t: '正在比对 ' + paths[i], i, n: paths.length });
    const t = tmpFile('h');
    try {
      await dev.getFile(paths[i], t);
      const h = crypto.createHash('sha1');
      for await (const c of fs.createReadStream(t, { highWaterMark: 1 << 20 })) h.update(c);
      out[paths[i]] = h.digest('hex');
    } catch (_) { } finally { cleanTmp(t); }
  }
  return out;
}
async function duplicates(dev, onStep) {
  const books = await library(dev);
  const cand = booktools.sizeCandidates(books);
  const hashes = await hashBooks(dev, cand.map((b) => b.path), onStep);
  return { groups: booktools.findDuplicates(books, hashes), total: books.length };
}
/** 批量删书，连同同名的 .sdr 文件夹（Kindle 的阅读位置 / 笔记） */
async function deleteBooks(dev, paths) {
  const res = { deleted: [], failed: [] };
  const dirCache = new Map();
  for (const p of paths || []) {
    if (!booktools.deletablePath(p)) { res.failed.push(p + '：这个不能删'); continue; }
    try {
      await dev.remove(p);
      res.deleted.push(p);
      const { dir, name } = split(p);
      if (!dirCache.has(dir)) dirCache.set(dir, (await dev.list(dir).catch(() => null)) || []);
      const sdr = dirCache.get(dir).find((i) => i.folder && i.name === name.replace(/\.[^.]+$/, '') + '.sdr');
      if (sdr) await dev.remove(join(dir, sdr.name)).catch(() => { });
    } catch (e) { res.failed.push(p + '：' + e.message); }
  }
  return res;
}
async function txtCheck(dev, rel) {
  const buf = await dev.readFile(rel);
  if (!buf) throw new Error('读不到这个文件');
  const d = encoding.detect(buf);
  const preview = encoding.decode(buf.subarray(0, Math.min(buf.length, 4000)), d.enc).slice(0, 200);
  return { path: rel, size: buf.length, enc: d.enc, label: d.label, confidence: d.confidence, needsFix: encoding.needsFix(d.enc), preview };
}
/** 转成 UTF-8 写回；keepOrig = 先把原文件改名为 .orig */
async function txtFix(dev, rel, keepOrig, forceEnc) {
  if (!booktools.deletablePath(rel) || !/\.txt$/i.test(rel)) throw new Error('只能修 documents 里的 TXT');
  const buf = await dev.readFile(rel);
  if (!buf) throw new Error('读不到这个文件');
  const r = encoding.toUtf8(buf, forceEnc);
  if (!r.changed) return { changed: false, label: r.label };
  const { dir, name } = split(rel);
  let orig = '';
  if (keepOrig) {
    const names = ((await dev.list(dir)) || []).map((i) => i.name);
    orig = booktools.origName(name, names);
    await dev.rename(rel, orig);
  }
  await dev.writeFile(rel, r.buf);
  return { changed: true, label: r.label, orig: orig ? join(dir, orig) : '', size: r.buf.length };
}

// ------------------------------------------------------------------ 8. 笔记导出
/** 写到电脑上的 outDir：Kindle标注/<书>.md，VeraDroid笔记/<书>.md */
async function notesExport(dev, outDir) {
  const res = { clippings: 0, books: 0, vdNotes: 0, files: [] };
  const buf = await dev.readFile(P.clippings).catch(() => null);
  if (buf && buf.length) {
    const list = clippings.exportAll(buf.toString('utf8'));
    if (list.length) {
      const d = path.join(outDir, 'Kindle标注');
      fs.mkdirSync(d, { recursive: true });
      for (const b of list) { fs.writeFileSync(path.join(d, b.name), b.content, 'utf8'); res.files.push(path.join(d, b.name)); res.clippings += b.count; }
      res.books = list.length;
    }
  }
  const notes = ((await dev.list(P.vdNotes).catch(() => null)) || []).filter((i) => !i.folder && /\.md$/i.test(i.name));
  if (notes.length) {
    const d = path.join(outDir, 'VeraDroid笔记');
    fs.mkdirSync(d, { recursive: true });
    for (const n of notes) {
      try { await dev.getFile(join(P.vdNotes, n.name), path.join(d, safeName(n.name))); res.vdNotes++; res.files.push(path.join(d, n.name)); } catch (_) { }
    }
  }
  return res;
}
async function notesPeek(dev) {
  const buf = await dev.readFile(P.clippings).catch(() => null);
  const books = buf ? clippings.exportAll(buf.toString('utf8')).map((b) => ({ title: b.title, author: b.author, count: b.count })) : [];
  const notes = ((await dev.list(P.vdNotes).catch(() => null)) || []).filter((i) => !i.folder && /\.md$/i.test(i.name)).map((i) => i.name);
  return { hasClippings: !!buf, books, vdNotes: notes };
}

module.exports = {
  P, walk, dirSize, healthScan, fixLaunch, launchFromBackup,
  backupList, backupCreate, backupInspect, backupRestore,
  saverList, saverWrite, saverDelete, saverDirs,
  fontList, fontAdd, fontDelete, fontPathOk,
  dictList, dictInstall, dictDelete,
  appList, appAdd, appCancel,
  library, duplicates, deleteBooks, txtCheck, txtFix,
  notesExport, notesPeek,
  removeBins: jailbreak.removeBins, removeFillers: jailbreak.removeFillers,
};
