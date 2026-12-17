'use strict';
const { app, BrowserWindow, ipcMain, dialog, shell, session, nativeImage } = require('electron');
const path = require('path');
const fs = require('fs');
const { detect, forget } = require('./core/detect');
const kindle = require('./core/kindle');
const models = require('./core/models');
const wifi = require('./core/wifi');
const jailbreak = require('./core/jailbreak');
const features = require('./core/features');
const saver = require('./core/saver');
const stardict = require('./core/stardict');
const encoding = require('./core/encoding');
const backupCore = require('./core/backup');
const device = require('./core/device');
const { tmpFile, cleanTmp } = device;
const i18n = require('./i18n');

// ---- 界面语言（docs/i18n.md）：设置存 userData/lang.txt；界面用 preload 同步拿词条表，对话框标题用 T()
const langFile = () => path.join(app.getPath('userData'), 'lang.txt');
function langPref() { try { const v = fs.readFileSync(langFile(), 'utf8').trim(); return i18n.CODES.includes(v) ? v : 'auto'; } catch (_) { return 'auto'; } }
let curLang = null, tFn = null;
function lang() { if (!curLang) curLang = i18n.resolve(langPref(), app.getLocale()); return curLang; }
function T(s) { if (!tFn) tFn = i18n.makeT(i18n.load(lang())); return tFn(s); }
ipcMain.on('i18n:get', (e) => { try { e.returnValue = { lang: lang(), pref: langPref(), table: i18n.load(lang()) }; } catch (_) { e.returnValue = { lang: 'zh', pref: 'auto', table: {} }; } });
ipcMain.handle('i18n:set', (_e, l) => {
  if (!i18n.CODES.includes(l)) return false;
  try { fs.writeFileSync(langFile(), l); } catch (_) { return false; }
  curLang = null; tFn = null;
  if (win && !win.isDestroyed()) win.setTitle(T('VeraDroid 电脑助手'));
  return true;
});

let win = null;
let det = { state: 'none' };
let kinfo = null;
let busy = 0;              // 正在做插线操作（安装 / 传书 / 读进度）时不重新识别，免得 MTP 会话打架
let pickedModel = {};      // 用户手动点选的机型：序列号（或 label）→ 机型 id
let wifiSess = null;
let polling = false;

function send(ch, data) { if (win && !win.isDestroyed()) win.webContents.send(ch, data); }

function publicDet() {
  return {
    state: det.state, mode: det.mode, label: det.label, msg: det.msg, readingSince: det.readingSince || 0,
    serialCode: models.codeOf(det.serial), info: kinfo ? Object.assign({}, kinfo, { model: effectiveModel() }) : null,
    platform: process.platform,
  };
}
function effectiveModel() {
  const k = det.serial || det.label || '';
  if (pickedModel[k]) return models.MODELS[pickedModel[k]];
  return kinfo ? kinfo.model : null;
}

// 读 Kindle 信息：限时。Windows MTP 卡住时以前会每一步等 2 分钟、一共二十来分钟；现在超时就放弃，先用序列号认出的机型
const INFO_TIMEOUT = process.platform === 'win32' ? 75000 : 45000;
async function readInfo(d) {
  let timer;
  const t = new Promise((_, rj) => { timer = setTimeout(() => { const e = new Error('timeout'); e.timeout = true; rj(e); }, INFO_TIMEOUT); });
  det.readingSince = Date.now();
  try { const r = await Promise.race([kindle.info(d), t]); det.msg = ''; return r; }
  catch (e) {
    if (e.timeout) { try { device.abortPs(); } catch (_) { } }
    det.msg = e.timeout ? '读取 Kindle 里的文件太慢，超过 ' + Math.round(INFO_TIMEOUT / 1000) + ' 秒还没读完。' : '读取 Kindle 信息出错：' + e.message;
    return kindle.minimalInfo(d, e.timeout ? 'timeout' : 'error');
  } finally { clearTimeout(timer); det.readingSince = 0; }
}

async function poll() {
  if (polling || busy) return;
  polling = true;
  try {
    const d = await detect();
    const changed = d.key !== det.key || d.state !== det.state;
    det = d;
    if (changed) {
      kinfo = null;
      send('device', publicDet());
      if (d.state === 'usb' || d.state === 'mtp') {
        busy++;
        try { kinfo = await readInfo(d); }
        finally { busy--; }
        send('device', publicDet());
      }
    }
  } catch (e) {
    console.error('detect', e);
  } finally { polling = false; }
}

async function withDevice(fn) {
  if (!(det.state === 'usb' || det.state === 'mtp')) throw new Error('还没连上 Kindle');
  busy++;
  try { return await fn(det.device); }
  catch (e) {
    if (det.state === 'mtp' && /nodevice|busy|nostorage/.test(e.code || '')) { forget(); det = { state: 'none' }; setTimeout(poll, 500); }
    throw e;
  } finally { busy--; }
}

function handle(ch, fn) {
  ipcMain.handle(ch, async (_e, ...args) => {
    try { return { ok: true, data: await fn(...args) }; }
    catch (e) { return { ok: false, msg: e.message || String(e), login: !!e.login }; }
  });
}

function desktopDir() { return process.env.VDPC_DESKTOP || app.getPath('desktop'); }
function stamp() {
  const d = new Date(), z = (n) => String(n).padStart(2, '0');
  return d.getFullYear() + z(d.getMonth() + 1) + z(d.getDate()) + '-' + z(d.getHours()) + z(d.getMinutes()) + z(d.getSeconds());
}
function uniquePath(dir, name) {
  let p = path.join(dir, name), i = 2;
  const ext = path.extname(name), base = name.slice(0, name.length - ext.length);
  while (fs.existsSync(p)) p = path.join(dir, base + '-' + (i++) + ext);
  return p;
}

// ------------------------------------------------------------------ IPC
handle('app:info', () => ({ version: app.getVersion(), platform: process.platform, arch: process.arch }));
handle('device:get', () => publicDet());
// 电脑助手自己的新版本：官网 static/tools/pc-latest.json 里写最新版本号，比这个大就在侧栏提示去下载（查不到就当没有）
const PC_LATEST = 'https://veradroid.wenjin.jp/static/tools/pc-latest.json';
handle('app:update', async () => {
  try {
    const j = await Promise.race([fetchJsonQuick(PC_LATEST), new Promise((_, rj) => setTimeout(() => rj(new Error('timeout')), 8000))]);
    const v = String((j && j.version) || '');
    if (!/^\d+(\.\d+)*$/.test(v) || require('./core/health').cmpVer(v, app.getVersion()) <= 0) return null;
    return { version: v, notes: String(j.notes || '').slice(0, 200), url: 'https://veradroid.wenjin.jp/guide/docs/tools' };
  } catch (_) { return null; }
});
handle('device:refresh', async () => { forget(); det = { state: 'none', key: '' }; await poll(); return publicDet(); });
handle('device:pickModel', (id) => {
  if (id && !models.MODELS[id]) throw new Error('机型不对');
  pickedModel[det.serial || det.label || ''] = id || undefined;
  send('device', publicDet());
  return publicDet();
});
handle('device:eject', async () => {
  if (det.state !== 'usb') return { unplug: true };
  const root = det.root;
  const { execFile } = require('child_process');
  await new Promise((resolve, reject) => {
    const cb = (err) => (err ? reject(new Error('推出失败：可能还有程序在用 Kindle 上的文件，请关掉后重试')) : resolve());
    if (process.platform === 'darwin') execFile('diskutil', ['eject', root], { timeout: 30000 }, cb);
    else if (process.platform === 'win32') {
      const drive = root.slice(0, 2);
      execFile('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command',
        "(New-Object -ComObject Shell.Application).Namespace(17).ParseName('" + drive + "').InvokeVerb('Eject'); Start-Sleep -Seconds 3"], { timeout: 30000, windowsHide: true }, cb);
    } else {
      // Linux：按包含它的最深挂载点卸（jmtpfs 的根是挂载点下面的“Internal Storage”，以前拿子目录去 umount / 查 /proc/mounts 都对不上）。
      //  gvfs（/run/user/<uid>/gvfs/mtp:host=…、~/.gvfs/…）→ gio mount -u 主机那一级；fuse.*（jmtpfs 等）→ fusermount -u；
      //  其它（udisks 挂的 U 盘，普通用户 umount 不了）→ gio → umount → udisksctl unmount + power-off
      const { mountOf } = require('./core/detect');
      const gv = root.match(/^(.*\/\.?gvfs\/[^/]+)/);
      const m = mountOf(root);
      const mp = m ? m.mnt : root;
      const tryAll = (cmds, last) => {
        const [c, ...rest] = cmds;
        if (!c) return cb(last);
        execFile(c[0], c.slice(1), { timeout: 30000 }, (e) => (e ? tryAll(rest, e) : cb()));
      };
      if (gv) tryAll([['gio', 'mount', '-u', gv[1]]]);
      else if (m && /^fuse\./.test(m.type)) tryAll([['fusermount', '-u', mp], ['fusermount3', '-u', mp], ['umount', mp]]);
      else {
        execFile('gio', ['mount', '-u', mp], { timeout: 30000 }, (e1) => {
          if (!e1) return cb();
          execFile('umount', [mp], { timeout: 30000 }, (e2) => {
            if (!e2) return cb();
            const blk = m ? m.dev : '';
            if (!/^\/dev\//.test(blk)) return cb(e2);
            execFile('udisksctl', ['unmount', '-b', blk], { timeout: 30000 }, (e3) => {
              if (e3) return cb(e3);
              // 整块盘：sdb1 → sdb（Kindle 都是 sdX；nvme / mmcblk 的分区名不是这样拼的，不去断电）
              const whole = /^\/dev\/sd[a-z]+\d*$/.test(blk) ? blk.replace(/\d+$/, '') : '';
              if (!whole) return cb();
              execFile('udisksctl', ['power-off', '-b', whole], { timeout: 30000 }, () => cb());
            });
          });
        });
      }
    }
  });
  forget(); det = { state: 'none', key: '' }; kinfo = null;
  send('device', publicDet());
  return { ejected: true };
});
handle('models:list', () => ({ list: models.pickList(), families: models.FAMILIES }));

handle('install:plan', async (variant) => {
  const m = effectiveModel();
  if (!m) throw new Error('请先选机型');
  const v = variant || models.recommend(m);
  const p = models.plan(m.family, v);
  const lv = await kindle.latest(m.family, v);
  return { plan: p, latest: lv, recommend: models.recommend(m), model: m };
});
handle('install:run', async (variant) => {
  const m = effectiveModel();
  if (!m) throw new Error('请先选机型');
  const r = await withDevice((dev) => kindle.install(dev, m.family, variant, (t, pct) => send('install:step', { t, pct }),
    { installed: !!(kinfo && (variant === 'mini' ? kinfo.mini : kinfo.full)) }));
  try { kinfo = await withDevice(() => readInfo(det)); } catch (_) { }
  send('device', publicDet());
  return r;
});

handle('uninstall:prepare', async (variant) => {
  const m = effectiveModel();
  return withDevice((dev) => kindle.prepareUninstall(dev, m ? m.family : 'pw6', variant));
});
handle('kual:install', async (variant) => withDevice((dev) => kindle.installKual(dev, variant, (t, pct) => send('install:step', { t, pct }))));

// ------------------------------------------------------------------ 一键越狱向导（逻辑在 core/jailbreak.js）
let jbCancel = false;
function jbStateFile() { return path.join(app.getPath('userData'), 'jb-state.json'); }
function jbKey() { return det.serial || det.label || 'kindle'; }
function jbLoad() { try { return JSON.parse(fs.readFileSync(jbStateFile(), 'utf8')) || {}; } catch (_) { return {}; } }
function jbSave(all) { try { fs.mkdirSync(path.dirname(jbStateFile()), { recursive: true }); fs.writeFileSync(jbStateFile(), JSON.stringify(all)); } catch (_) { } }

handle('jb:scan', async (fwText) => {
  const m = effectiveModel();
  await refreshVera();
  const r = await withDevice((dev) => jailbreak.scan(dev, kinfo));
  const fw = jailbreak.parseFirmware(fwText) || r.firmware;
  const saved = jbLoad()[jbKey()] || null;
  return Object.assign(r, { model: m, fwUsed: fw, fwFromDevice: !!r.firmware, rec: jailbreak.recommend(m && m.id, fw), methods: jailbreak.METHODS, books: jailbreak.BOOKS, guide: jailbreak.GUIDE, saved });
});
handle('jb:recommend', (fwText) => {
  const m = effectiveModel();
  return { rec: jailbreak.recommend(m && m.id, fwText), fw: jailbreak.parseFirmware(fwText) };
});
handle('jb:cancel', () => { jbCancel = true; return true; });
// 越狱前从 kindlemodding.org/vera 刷新一次“机型 → 固件”表（失败就用内置表）
let veraFresh = 0;
async function refreshVera() {
  if (Date.now() - veraFresh < 3600e3) return;
  try {
    const buf = await Promise.race([kindle.fetchBuf(jailbreak.VERA_PAGE + '?t=' + Date.now()), new Promise((_, rj) => setTimeout(() => rj(new Error('timeout')), 6000))]);
    const t = jailbreak.parseVeraPage(buf.toString('utf8'));
    if (t) { jailbreak.setVeraTable(t); veraFresh = Date.now(); }
  } catch (_) { }
}
/** opts = { method, bins: [要删的名字], fill: true/false } */
handle('jb:prepare', async (opts) => {
  const mt = jailbreak.METHODS[opts && opts.method];
  if (!mt || !mt.book) throw new Error('这个方法不能自动准备');
  jbCancel = false;
  const step = (t, pct) => send('jb:step', { t, pct });
  const out = await withDevice(async (dev) => {
    const res = { removed: [], fill: null, book: null };
    // 记下越狱前 USB 里能看到的东西，重启后对比
    const root0 = (await dev.list('')) || [], docs0 = (await dev.list('documents')) || [];
    if (opts.bins && opts.bins.length) { step('正在删除根目录里的更新包…', 2); res.removed = await jailbreak.removeBins(dev, opts.bins); }
    if (opts.fill) {
      step('正在计算要填多少空间…', 5);
      res.fill = await jailbreak.fill(dev, (p) => step(p.t + (p.total ? '（' + kindle.fmtSize(p.written) + ' / ' + kindle.fmtSize(p.total) + '）' : ''), 5 + (p.total ? Math.round(80 * p.written / p.total) : 0)), () => jbCancel);
    }
    if (jbCancel) { const e = new Error('已取消'); e.cancelled = true; throw e; }
    const list = mt.id === 'vera' ? ['fontcal', jailbreak.veraBook(opts.model, opts.fw)] : [mt.book];
    if (list.some((b) => !b)) throw new Error('这个机型和固件没有对应的 Véra 书');
    res.books = [];
    for (let k = 0; k < list.length; k++) {
      res.books.push(await jailbreak.putBook(dev, list[k], kindle.fetchBuf, (t, s, tot) => step(t, 88 + Math.round((k + (tot ? s / tot : 0)) * 10 / list.length))));
    }
    res.book = res.books[res.books.length - 1];
    res.free = await jailbreak.freeNow(dev);
    const all = jbLoad();
    all[jbKey()] = { at: Date.now(), method: mt.id, root: root0.map((i) => i.name), docs: docs0.map((i) => i.name) };
    jbSave(all);
    step('准备好了', 100);
    return res;
  });
  try { kinfo = await withDevice(() => readInfo(det)); send('device', publicDet()); } catch (_) { }
  return out;
});
handle('jb:check', async () => {
  const before = jbLoad()[jbKey()] || null;
  return withDevice(async (dev) => {
    const root = (await dev.list('')) || [], docs = (await dev.list('documents')) || [];
    const r = jailbreak.judgeAfter(before, root, docs);
    r.hadBefore = !!before;
    r.free = await jailbreak.freeNow(dev);
    return r;
  });
});
handle('jb:removeBins', (names) => withDevice((dev) => jailbreak.removeBins(dev, names)));
/** 越狱成功后一次收尾：删 *.bin、占位文件、越狱用的书 */
handle('jb:cleanup', async () => {
  const out = await withDevice(async (dev) => {
    const root = (await dev.list('')) || [];
    const bins = await jailbreak.removeBins(dev, jailbreak.binCleanupList(root).map((i) => i.name));
    const fillers = await jailbreak.removeFillers(dev);
    const books = await jailbreak.removeJbBooks(dev);
    return { bins, fillers, books, free: await jailbreak.freeNow(dev) };
  });
  const all = jbLoad(); delete all[jbKey()]; jbSave(all);
  try { kinfo = await withDevice(() => readInfo(det)); send('device', publicDet()); } catch (_) { }
  return out;
});
handle('jb:finish', async () => {
  const removed = await withDevice((dev) => jailbreak.removeFillers(dev));
  const all = jbLoad(); delete all[jbKey()]; jbSave(all);
  try { kinfo = await withDevice(() => readInfo(det)); send('device', publicDet()); } catch (_) { }
  return removed;
});
handle('jb:removeFillers', () => withDevice((dev) => jailbreak.removeFillers(dev)));

handle('books:list',() => withDevice((dev) => kindle.listBooks(dev)));
handle('books:pick', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择要传到 Kindle 的书'), properties: ['openFile', 'multiSelections'],
    filters: [{ name: T('电子书'), extensions: ['epub', 'mobi', 'azw', 'azw3', 'kfx', 'pdf', 'txt', 'prc', 'docx', 'doc', 'cbz', 'fb2', 'umd'] }, { name: T('所有文件'), extensions: ['*'] }] });
  return r.canceled ? [] : r.filePaths;
});
handle('books:add', async (paths) => {
  const done = [], failed = [];
  for (let i = 0; i < (paths || []).length; i++) {
    const p = paths[i];
    try {
      const st = fs.statSync(p);
      if (!st.isFile()) throw new Error('不是文件');
      await withDevice((dev) => kindle.addBook(dev, p, (s, t) => send('books:progress', { i, n: paths.length, name: path.basename(p), s, t })));
      done.push(path.basename(p));
    } catch (e) { failed.push(path.basename(p) + '：' + e.message); }
  }
  return { done, failed };
});
handle('books:delete', (name) => withDevice((dev) => kindle.deleteBook(dev, name)));

handle('progress:read', () => withDevice((dev) => kindle.readProgress(dev)));
handle('progress:export', async (kind) => {
  const p = await withDevice((dev) => kindle.readProgress(dev));
  if (!p) throw new Error('Kindle 上还没有阅读进度（documents/.vdsync/progress.json）');
  const csv = kind === 'csv';
  const r = await dialog.showSaveDialog(win, {
    title: T(csv ? '导出阅读进度（表格）' : '备份阅读进度'),
    defaultPath: path.join(app.getPath('documents'), (csv ? 'Kindle阅读进度-' : 'Kindle进度备份-') + stamp() + (csv ? '.csv' : '.json')),
    filters: csv ? [{ name: T('CSV 表格'), extensions: ['csv'] }] : [{ name: 'JSON', extensions: ['json'] }],
  });
  if (r.canceled) return null;
  fs.writeFileSync(r.filePath, csv ? kindle.progressCsv(p) : JSON.stringify(p.raw, null, 2));
  return r.filePath;
});
handle('progress:restore', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择之前备份的进度文件'), properties: ['openFile'], filters: [{ name: 'JSON', extensions: ['json'] }] });
  if (r.canceled) return null;
  let j;
  try { j = JSON.parse(fs.readFileSync(r.filePaths[0], 'utf8')); } catch (_) { throw new Error('这不是进度备份文件'); }
  if (!j || !Array.isArray(j.books)) throw new Error('这不是进度备份文件');
  return withDevice((dev) => kindle.pushProgress(dev, j.books));
});

handle('logs:collect', async () => {
  const out = uniquePath(desktopDir(), 'VeraDroid-日志-' + stamp() + '.zip');
  const r = await withDevice(() => kindle.collectLogs(det, kinfo ? Object.assign({}, kinfo, { model: effectiveModel() }) : null, out, app.getVersion(), (t) => send('logs:step', t)));
  if (!process.env.VDPC_DESKTOP) shell.showItemInFolder(out);
  return r;
});

handle('wifi:scan', async () => wifi.scan((f) => send('wifi:found', f), (d, t) => send('wifi:scanProgress', { d, t })));
handle('wifi:login', async (ip, pin) => {
  if (!/^\d{1,3}(\.\d{1,3}){3}(:\d{1,5})?$/.test(String(ip || '').trim())) throw new Error('IP 地址格式不对，应该像 192.168.1.23');
  if (!/^\d{4}$/.test(String(pin || '').trim())) throw new Error('PIN 是 Kindle 屏幕上显示的 4 位数字');
  const s = new wifi.Session(String(ip).trim());
  const st = await s.login(pin);
  wifiSess = s;
  let ov = null;
  try { ov = await s.overview(); } catch (_) { }
  return { state: st, overview: ov, ip: s.ip };
});
function needWifi() { if (!wifiSess) { const e = new Error('请先连接 Kindle（输入 IP 和 PIN）'); e.login = true; throw e; } return wifiSess; }
handle('wifi:overview', () => needWifi().overview());
handle('wifi:screenshot', async () => {
  const png = await needWifi().screenshot();
  const out = uniquePath(desktopDir(), 'Kindle截屏-' + stamp() + '.png');
  fs.writeFileSync(out, png);
  return { path: out, dataUrl: 'data:image/png;base64,' + png.toString('base64') };
});
handle('wifi:diag', () => needWifi().diagUpload((i) => send('wifi:diagStep', i)));
handle('wifi:restart', () => needWifi().restart());
handle('wifi:open', async () => {
  const s = needWifi();
  const part = 'vdweb-' + s.ip;
  const ses = session.fromPartition(part);
  await ses.cookies.set({ url: s.webUrl(), name: 'vdt', value: s.sessionValue(), path: '/', httpOnly: true, sameSite: 'strict' });
  const w = new BrowserWindow({ width: 1180, height: 860, title: T('Kindle 管理网页 - ') + s.ip, parent: win, autoHideMenuBar: true,
    webPreferences: { partition: part, contextIsolation: true, nodeIntegration: false, sandbox: true } });
  w.webContents.setWindowOpenHandler(({ url }) => { if (/^https?:/.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  // 网页里“下载”（截屏、文件）存到“下载”文件夹
  ses.on('will-download', (_ev, item) => { item.setSavePath(uniquePath(app.getPath('downloads'), item.getFilename())); });
  await w.loadURL(s.webUrl());
  return true;
});

// ------------------------------------------------------------------ 0.3：体检 / 备份 / 屏保 / 字体 / 词典 / 应用 / 书库工具 / 笔记（读写逻辑在 core/features.js）
async function fetchJsonQuick(url) { return JSON.parse((await kindle.fetchBuf(url + (url.includes('?') ? '&' : '?') + 'pc=' + Date.now())).toString('utf8')); }
async function refreshInfo() { try { kinfo = await withDevice(() => readInfo(det)); send('device', publicDet()); } catch (_) { } }

handle('health:scan', () => withDevice((dev) => features.healthScan(dev, kinfo, effectiveModel(), fetchJsonQuick, (t) => send('health:step', t))));
handle('health:fixLaunch', () => withDevice((dev) => features.fixLaunch(dev)));

// 备份与恢复
let bkCancel = false;
handle('backup:cats', () => backupCore.CATS);
handle('backup:list', async (cats) => {
  const list = await withDevice((dev) => features.backupList(dev, (cats || []).filter((c) => backupCore.CAT_IDS.includes(c))));
  return { files: list, summary: backupCore.summarize(list), total: list.reduce((a, f) => a + f.size, 0) };
});
handle('backup:create', async (files) => {
  const list = (files || []).filter((f) => f && backupCore.categoryOf(f.path) === f.cat);
  if (!list.length) throw new Error('没有要备份的文件');
  const r = await dialog.showSaveDialog(win, { title: T('备份存到哪里'), defaultPath: path.join(app.getPath('documents'), 'Kindle备份-' + stamp() + '.zip'), filters: [{ name: 'zip', extensions: ['zip'] }] });
  if (r.canceled) return null;
  bkCancel = false;
  const m = effectiveModel();
  const meta = { app: 'VeraDroid 电脑助手 ' + app.getVersion(), model: m ? m.name : '', firmware: kinfo && kinfo.firmware || '' };
  const out = await withDevice((dev) => features.backupCreate(dev, list, r.filePath, meta, (s) => send('backup:step', s), () => bkCancel));
  if (!process.env.VDPC_DESKTOP) shell.showItemInFolder(out.path);
  return out;
});
handle('backup:cancel', () => { bkCancel = true; return true; });
handle('backup:open', async (p) => {
  let zip = p;
  if (!zip) {
    const r = await dialog.showOpenDialog(win, { title: T('选择备份文件'), properties: ['openFile'], filters: [{ name: 'zip', extensions: ['zip'] }] });
    if (r.canceled) return null;
    zip = r.filePaths[0];
  }
  const info = await withDevice((dev) => features.backupInspect(dev, zip));
  return Object.assign({ zip }, info);
});
handle('backup:restore', async (zip, items) => {
  const r = await withDevice((dev) => features.backupRestore(dev, zip, items || [], (s) => send('backup:step', s)));
  refreshInfo();
  return r;
});

// 屏保
function thumbOf(buf, h) {
  const img = nativeImage.createFromBuffer(buf);
  if (img.isEmpty()) return '';
  return img.resize({ height: h || 160, quality: 'good' }).toDataURL();
}
function loadImage(p, dw, dh) {
  let img = nativeImage.createFromPath(p);
  if (img.isEmpty()) throw new Error(path.basename(p) + '：打不开这张图（支持 JPG / PNG）');
  let { width, height } = img.getSize();
  // 太大的照片先用系统缩一下，省内存（还留 2 倍余量给后面的面积平均）
  const k = Math.sqrt((width * height) / (4 * dw * dh));
  if (k > 1.5) { img = img.resize({ width: Math.round(width / k), quality: 'best' }); ({ width, height } = img.getSize()); }
  return { px: img.toBitmap(), w: width, h: height };
}
function saverOpts(o) {
  o = o || {};
  const w = Math.round(+o.w), h = Math.round(+o.h);
  if (!(w >= 200 && w <= 4000 && h >= 200 && h <= 4000)) throw new Error('分辨率不对');
  return { w, h, mode: o.mode === 'contain' ? 'contain' : 'cover', rotate: [0, 90, 180, 270].includes(+o.rotate) ? +o.rotate : 0,
    brightness: Math.max(-0.5, Math.min(0.5, +o.brightness || 0)), contrast: Math.max(0.5, Math.min(2, +o.contrast || 1)) };
}
handle('saver:res', () => { const m = effectiveModel(); return { model: m, res: saver.resolutionFor(m && m.id), common: saver.COMMON }; });
handle('saver:list', async () => {
  const list = await withDevice((dev) => features.saverList(dev, kinfo));
  for (const s of list) {
    try { const b = await withDevice((dev) => dev.readFile(s.path)); s.thumb = b ? thumbOf(b, 150) : ''; } catch (_) { s.thumb = ''; }
  }
  return list;
});
handle('saver:pick', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择图片'), properties: ['openFile', 'multiSelections'], filters: [{ name: T('图片'), extensions: ['jpg', 'jpeg', 'png'] }] });
  return r.canceled ? [] : r.filePaths;
});
handle('saver:preview', (p, o) => {
  const opts = saverOpts(o);
  const im = loadImage(p, opts.w, opts.h);
  const png = saver.makeSaver(im.px, im.w, im.h, opts);
  return thumbOf(png, 320);
});
handle('saver:make', async (paths, o) => {
  const opts = saverOpts(o);
  const done = [], failed = [];
  const now = new Date();
  for (let i = 0; i < (paths || []).length; i++) {
    send('saver:step', { i, n: paths.length, name: path.basename(paths[i]) });
    try {
      const im = loadImage(paths[i], opts.w, opts.h);
      const png = saver.makeSaver(im.px, im.w, im.h, opts);
      const name = saver.saverName(i, now);
      await withDevice((dev) => features.saverWrite(dev, name, png, kinfo));
      done.push(name);
    } catch (e) { failed.push(path.basename(paths[i]) + '：' + e.message); }
  }
  return { done, failed };
});
handle('saver:delete', (names) => withDevice((dev) => features.saverDelete(dev, names, kinfo)));

// 字体
handle('font:list', () => withDevice((dev) => features.fontList(dev)));
handle('font:pick', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择字体文件'), properties: ['openFile', 'multiSelections'], filters: [{ name: T('字体'), extensions: ['ttf', 'otf', 'ttc'] }] });
  return r.canceled ? [] : r.filePaths.map((p) => ({ path: p, name: path.basename(p), size: fs.statSync(p).size }));
});
handle('font:add', async (paths, where) => {
  const done = [], failed = [];
  for (const p of paths || []) {
    try { done.push(await withDevice((dev) => features.fontAdd(dev, p, where))); } catch (e) { failed.push(path.basename(p) + '：' + e.message); }
  }
  return { done, failed };
});
handle('font:delete', (paths) => withDevice((dev) => features.fontDelete(dev, paths)));

// 词典：选好的来源先在电脑上解开、校验，确认后再写
let dictPending = [];
handle('dict:list', () => withDevice((dev) => features.dictList(dev)));
handle('dict:pick', async (kind) => {
  const r = await dialog.showOpenDialog(win, kind === 'folder'
    ? { title: T('选择词典文件夹'), properties: ['openDirectory'] }
    : { title: T('选择词典压缩包'), properties: ['openFile'], filters: [{ name: T('词典'), extensions: ['zip', 'gz', 'tgz', 'bz2', 'tbz2', 'tar', 'ifo'] }] });
  if (r.canceled) return null;
  const entries = stardict.readSource(r.filePaths[0]);
  dictPending = stardict.findDicts(entries);
  if (!dictPending.length) throw new Error('里面没找到 StarDict 词典（要有 .ifo 文件）');
  return dictPending.map((d, i) => ({ id: i, bookname: d.bookname, wordcount: d.wordcount, ok: d.ok, problems: d.problems, size: d.size, files: d.files.map((f) => f.name), folder: stardict.folderName(d.bookname) }));
});
handle('dict:install', async (ids) => {
  const done = [], failed = [];
  for (const id of ids || []) {
    const d = dictPending[id];
    if (!d || !d.ok) continue;
    try { done.push(await withDevice((dev) => features.dictInstall(dev, d))); } catch (e) { failed.push(d.bookname + '：' + e.message); }
  }
  dictPending = [];
  return { done, failed };
});
handle('dict:delete', (d) => withDevice((dev) => features.dictDelete(dev, d)));

// 应用
handle('app:list', () => withDevice((dev) => features.appList(dev)));
handle('app:pick', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择 APK'), properties: ['openFile', 'multiSelections'], filters: [{ name: T('安卓应用'), extensions: ['apk'] }] });
  return r.canceled ? [] : r.filePaths.map((p) => ({ path: p, name: path.basename(p), size: fs.statSync(p).size }));
});
handle('app:add', async (paths) => {
  const done = [], failed = [];
  for (const p of paths || []) {
    try { done.push(await withDevice((dev) => features.appAdd(dev, p))); } catch (e) { failed.push(path.basename(p) + '：' + e.message); }
  }
  return { done, failed };
});
handle('app:cancel', (names) => withDevice((dev) => features.appCancel(dev, names)));
handle('app:wifiState', () => (wifiSess ? { ip: wifiSess.ip } : null));
handle('app:wifiInstall', async (paths) => {
  const s = needWifi();
  const done = [], failed = [];
  for (let i = 0; i < (paths || []).length; i++) {
    const p = paths[i];
    try {
      const r = await s.uploadApk(p, (a, b) => send('app:step', { i, n: paths.length, name: path.basename(p), s: a, t: b }));
      done.push(path.basename(p) + (r.msg ? '：' + r.msg : ''));
    } catch (e) { if (e.login) throw e; failed.push(path.basename(p) + '：' + e.message); }
  }
  return { done, failed };
});

// 书库工具
handle('lib:list', () => withDevice((dev) => features.library(dev)));
handle('lib:dups', () => withDevice((dev) => features.duplicates(dev, (s) => send('lib:step', s))));
handle('lib:delete', async (paths) => { const r = await withDevice((dev) => features.deleteBooks(dev, paths)); refreshInfo(); return r; });
handle('txt:check', (p) => withDevice((dev) => features.txtCheck(dev, p)));
handle('txt:fix', (p, keepOrig) => withDevice((dev) => features.txtFix(dev, p, !!keepOrig)));
handle('txt:pickLocal', async () => {
  const r = await dialog.showOpenDialog(win, { title: T('选择 TXT'), properties: ['openFile', 'multiSelections'], filters: [{ name: 'TXT', extensions: ['txt'] }] });
  if (r.canceled) return [];
  return r.filePaths.map((p) => {
    const buf = fs.readFileSync(p);
    const d = encoding.detect(buf);
    return { path: p, name: path.basename(p), size: buf.length, enc: d.enc, label: d.label, needsFix: encoding.needsFix(d.enc),
      preview: encoding.decode(buf.subarray(0, Math.min(buf.length, 4000)), d.enc).slice(0, 120) };
  });
});
/** 电脑上的 TXT：转好 UTF-8 再传进 documents（电脑上的原文件不动） */
handle('txt:uploadFixed', async (paths) => {
  const done = [], failed = [];
  for (const p of paths || []) {
    const t = tmpFile(path.basename(p));
    try {
      const r = encoding.toUtf8(fs.readFileSync(p));
      fs.writeFileSync(t, r.buf);
      await withDevice((dev) => kindle.addBook(dev, t));
      done.push(path.basename(p) + (r.changed ? '（' + r.label + ' → UTF-8）' : '（本来就是 UTF-8）'));
    } catch (e) { failed.push(path.basename(p) + '：' + e.message); } finally { cleanTmp(t); }
  }
  return { done, failed };
});

// 笔记导出
handle('notes:peek', () => withDevice((dev) => features.notesPeek(dev)));
handle('notes:export', async () => {
  let base = process.env.VDPC_DESKTOP;
  if (!base) {
    const r = await dialog.showOpenDialog(win, { title: T('笔记存到哪个文件夹'), defaultPath: app.getPath('documents'), properties: ['openDirectory', 'createDirectory'] });
    if (r.canceled) return null;
    base = r.filePaths[0];
  }
  const out = uniquePath(base, 'Kindle笔记-' + stamp());
  fs.mkdirSync(out, { recursive: true });
  const r = await withDevice((dev) => features.notesExport(dev, out));
  if (!r.files.length) { try { fs.rmdirSync(out); } catch (_) { } throw new Error('Kindle 上没有找到标注（My Clippings.txt）和 VeraDroid 笔记'); }
  if (!process.env.VDPC_DESKTOP) shell.openPath(out);
  return Object.assign(r, { dir: out });
});

handle('open:url', (url) => {
  // 只允许打开官网和 kindlemodding.org（越狱教程 / Véra 页面）
  if (!/^https:\/\/(veradroid\.wenjin\.jp|kindlemodding\.org)(\/|$)/.test(url)) throw new Error('不允许');
  return shell.openExternal(url);
});
handle('open:path', (p) => { shell.showItemInFolder(p); return true; });

// ------------------------------------------------------------------ 窗口
function createWindow() {
  win = new BrowserWindow({
    width: 1080, height: 760, minWidth: 900, minHeight: 620, title: T('VeraDroid 电脑助手'), show: false,
    backgroundColor: '#f6f5f1',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false, sandbox: false },
  });
  win.setMenuBarVisibility(false);
  win.loadFile(path.join(__dirname, 'ui', 'index.html'));
  win.once('ready-to-show', () => win.show());
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e) => e.preventDefault());
}

app.whenReady().then(() => {
  createWindow();
  poll();
  setInterval(poll, process.platform === 'win32' ? 4000 : 2500);
  if (process.env.VDPC_SELFTEST) {
    // 自检：开窗口 → 截一张图 → 退出（打包后在命令行里验证能启动）
    // VDPC_SELFTEST_STEPS 可以指定一个 JSON 文件：[{js:"渲染进程里执行的代码", wait:毫秒, shot:"截图文件"}]，用来自动点界面
    setTimeout(async () => {
      try {
        const steps = process.env.VDPC_SELFTEST_STEPS ? JSON.parse(fs.readFileSync(process.env.VDPC_SELFTEST_STEPS, 'utf8')) : [];
        for (const s of steps) {
          if (s.js) { const r = await win.webContents.executeJavaScript(s.js, true).catch((e) => 'ERR ' + e.message); if (r !== undefined) console.log('STEP ' + JSON.stringify(r)); }
          if (s.wait) await new Promise((res) => setTimeout(res, s.wait));
          if (s.shot) fs.writeFileSync(s.shot, (await win.webContents.capturePage()).toPNG());
          if (s.shotOther) { const o = BrowserWindow.getAllWindows().find((w) => w !== win); if (o) fs.writeFileSync(s.shotOther, (await o.webContents.capturePage()).toPNG()); }
        }
        const img = await win.webContents.capturePage();
        fs.writeFileSync(process.env.VDPC_SELFTEST, img.toPNG());
        console.log('SELFTEST OK ' + JSON.stringify(publicDet()));
      } catch (e) { console.log('SELFTEST FAIL ' + e.message); }
      app.quit();
    }, +(process.env.VDPC_SELFTEST_DELAY || 4000));
  }
});
app.on('window-all-closed', () => app.quit());
