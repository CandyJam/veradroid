'use strict';
// 体检：根据读到的信息给每一项打“正常 / 建议处理 / 提示”，附一句话说明。纯逻辑（读设备在 features.js）。
const jailbreak = require('./jailbreak');

const SITE = 'https://veradroid.wenjin.jp';
const MB = 1048576;

/** 这条线的最新版本号在哪（按 models.js 的家族） */
function latestUrls(family) {
  if (!family) return [];
  const own = SITE + '/static/bootstrap-' + family + '.json';
  // pw6 线以前一直用 bootstrap.json，新地址查不到时退回老地址
  return family === 'pw6' ? [own, SITE + '/static/bootstrap.json'] : [own];
}

function verParts(v) { return String(v || '').replace(/^v/i, '').split(/[.\-+]/).map((x) => (/^\d+$/.test(x) ? +x : x)); }
/** 比较版本号：a<b 返回负数 */
function cmpVer(a, b) {
  const x = verParts(a), y = verParts(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const p = x[i] == null ? 0 : x[i], q = y[i] == null ? 0 : y[i];
    if (p === q) continue;
    if (typeof p === 'number' && typeof q === 'number') return p - q;
    return String(p) < String(q) ? -1 : 1;
  }
  return 0;
}

function fmt(n) {
  if (n == null || isNaN(n)) return '未知';
  if (n >= 1 << 30) return (n / (1 << 30)).toFixed(2) + ' GB';
  if (n >= MB) return (n / MB).toFixed(1) + ' MB';
  if (n >= 1024) return Math.round(n / 1024) + ' KB';
  return n + ' B';
}

/** 根目录里的东西 → { bins: [...], fillers: [...] } */
function rootJunk(rootItems) {
  const items = rootItems || [];
  return {
    bins: jailbreak.binCleanupList(items).map((i) => ({ name: i.name, size: i.size || 0, folder: !!i.folder })),
    fillers: items.filter((i) => !i.folder && jailbreak.isFiller(i.name)).map((i) => ({ name: i.name, size: i.size || 0 })),
  };
}

/**
 * 空间占用分类。sizes = { books, vdprog, vddata, backups }（字节，可能是“至少”），space = { free, total }
 * 返回 [{ id, name, size, approx }]，“其他”= 已用 − 前面几项
 */
function spaceBreakdown(sizes, space, approx) {
  const s = sizes || {};
  const list = [
    { id: 'books', name: '书（documents）', size: s.books || 0 },
    { id: 'vdprog', name: 'VeraDroid 程序（veradroid）', size: s.vdprog || 0 },
    { id: 'vddata', name: 'VeraDroid 数据（system/veradroid）', size: s.vddata || 0 },
    { id: 'backups', name: '备份（veradroid/backup）', size: s.backups || 0 },
  ];
  if (space && space.total) {
    const used = space.total - (space.free || 0);
    const known = list.reduce((a, b) => a + b.size, 0);
    list.push({ id: 'other', name: '其他（Kindle 系统、字体、别的文件）', size: Math.max(0, used - known) });
  }
  for (const i of list) i.approx = !!(approx && approx[i.id]);
  return list;
}

/**
 * 输入：{ space, firmware, model, vd: {version}|null, mini, latest: ''|'x.y', latestError, rootItems, sizes, approx }
 * 输出：[{ id, title, status: ok|warn|info, value, text, action }]
 */
function judge(inp) {
  const out = [];
  const add = (id, title, status, value, text, action) => out.push({ id, title, status, value, text, action: action || null });
  const sp = inp.space;

  // 剩余空间
  if (!sp || sp.free == null) add('space', '剩余空间', 'info', '读不到', '这种连接方式读不到剩余空间，不影响使用。');
  else if (sp.free < 300 * MB) add('space', '剩余空间', 'warn', fmt(sp.free), '空间太少了：VeraDroid 和 Kindle 都可能出问题，建议删些书或旧备份，留出 1 GB 以上。');
  else if (sp.free < 1024 * MB) add('space', '剩余空间', 'warn', fmt(sp.free), '不到 1 GB，更新 VeraDroid 时可能不够，建议清理一下。');
  else add('space', '剩余空间', 'ok', fmt(sp.free) + ' / 共 ' + fmt(sp.total), '够用。');

  // 型号
  if (inp.model) add('model', '型号', 'ok', inp.model.name, inp.model.note || '认出来了。');
  else add('model', '型号', 'warn', '认不出', '在“我的 Kindle”页点选一下机型，体检和屏保尺寸才准。', 'pickModel');

  // 固件
  if (inp.firmware) {
    const fw = jailbreak.parseFirmware(inp.firmware);
    add('firmware', '固件', 'ok', fw || inp.firmware, '读到了 system/version.txt。');
  } else add('firmware', '固件', 'info', '读不到', '这台 Kindle 的 USB 里看不到 system/version.txt（新机型常见），可以在 Kindle 的“设置 → 设备选项 → 设备信息”里看。');

  // VeraDroid 版本
  const cur = inp.vd && inp.vd.version;
  if (!inp.vd) add('vd', 'VeraDroid', 'info', inp.mini ? '只装了 Mini' : '没装', inp.mini ? 'Mini 版的更新在“安装 / 更新”页看。' : '还没装完整版，想装去“安装 / 更新”页。');
  else if (!inp.latest) add('vd', 'VeraDroid', 'info', cur || '已装（版本未知）', inp.latestError ? '查不到最新版（电脑没联网或官网暂时打不开）。' : '查不到最新版。');
  else if (!cur) add('vd', 'VeraDroid', 'info', '已装（版本未知）', '官网最新是 ' + inp.latest + '，读不到本机版本，可以去“安装 / 更新”覆盖一次。', 'update');
  else if (cmpVer(cur, inp.latest) < 0) add('vd', 'VeraDroid', 'warn', cur + ' → ' + inp.latest, '有新版本，建议更新。', 'update');
  else add('vd', 'VeraDroid', 'ok', cur, '已经是最新版（官网 ' + inp.latest + '）。');

  // 书库入口（#40）
  if (inp.launch) {
    if (inp.launch.ok) add('launch', '书库入口', 'ok', '在', 'Kindle 书库里有“VeraDroid 启动”。');
    else if (inp.launch.canFix) add('launch', '书库入口', 'warn', '不见了', 'Kindle 书库里的“VeraDroid 启动”不见了（VeraDroid 本身还在）。可以一键写回，拔线后在书库里就能看到。', 'fixLaunch');
    else add('launch', '书库入口', 'warn', '不见了', '书库里的“VeraDroid 启动”不见了，程序目录里也没有备用入口。请在 KUAL 里打开 VeraDroid，或重新安装一次。');
  }

  // 根目录：系统升级包、越狱占位
  const junk = rootJunk(inp.rootItems);
  if (junk.bins.length) {
    add('bins', '系统升级包', 'warn', junk.bins.map((b) => b.name).join('、'),
      '根目录有亚马逊的自动升级包，Kindle 联网后会自己升级，越狱和 VeraDroid 可能就没了。建议删掉。', 'delBins');
  } else add('bins', '系统升级包', 'ok', '没有', '根目录没有 *.bin / update.bin.tmp.partial。');
  if (junk.fillers.length) {
    add('fillers', '越狱占位文件', 'warn', junk.fillers.length + ' 个，共 ' + fmt(junk.fillers.reduce((a, b) => a + b.size, 0)),
      '越狱时为了占满空间写的文件还在，越狱成功了就可以删掉，腾出空间。', 'delFillers');
  } else add('fillers', '越狱占位文件', 'ok', '没有', '没有残留。');

  // 空间占用
  if (inp.sizes) {
    const bd = spaceBreakdown(inp.sizes, sp, inp.approx);
    const backups = (bd.find((x) => x.id === 'backups') || {}).size || 0;
    const value = bd.map((x) => x.name.replace(/（.*/, '') + ' ' + (x.approx ? '≥' : '') + fmt(x.size)).join('，');
    if (backups > 1024 * MB) add('usage', '空间占用', 'warn', value, '旧备份占了 ' + fmt(backups) + '，可以在 VeraDroid 的设置里删掉不要的旧备份。');
    else add('usage', '空间占用', 'ok', value, '各部分占用正常。');
    out[out.length - 1].breakdown = bd;
  }
  return out;
}

module.exports = { latestUrls, cmpVer, judge, rootJunk, spaceBreakdown, fmt };
