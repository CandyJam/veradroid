'use strict';
/* global vd, $, esc, call, toast, modal, fmtSize, fmtTime, connected, notConnectedHtml, bindRetry, go, model, DEV, PAGES, PAGE */
// 0.3 新页面：体检、书库整理（排序批量删 / 重复书 / TXT 乱码）、笔记导出、词典、屏保、字体、应用、备份与恢复。
// 共用 app.js 里的 $ / call / modal / toast 等。所有写入 / 删除先把要动的文件列出来让用户确认。

// ------------------------------------------------------------------ 公用
function listModal(title, intro, lines, okText, danger) {
  const box = document.querySelector('.modal-box');
  box.classList.add('wide');
  const html = (intro ? '<p>' + intro + '</p>' : '') +
    '<div class="flist">' + lines.map((l) => (typeof l === 'string' ? '<div>' + esc(l) + '</div>' : '<div class="' + (l.cls || '') + '">' + esc(l.text) + '</div>')).join('') + '</div>' +
    '<p class="muted">共 ' + lines.length + ' 项。</p>';
  return modal(title, html, [['取消', false, 'ghost'], [okText || '确定', true, danger ? 'red' : '']]).then((v) => { box.classList.remove('wide'); return v; });
}
function needDev(body, what) {
  if (connected()) return true;
  body.innerHTML = notConnectedHtml(what);
  bindRetry();
  return false;
}
function st(id, cls, html) { const e = $(id); if (e) { e.className = 'status ' + (cls || ''); e.innerHTML = html; } }
const SPIN = '<span class="spin"></span>';
function resultHtml(r, okWord) {
  return (r.done && r.done.length ? okWord + ' ' + r.done.length + ' 个。' : '') +
    (r.failed && r.failed.length ? '<br>没成功：<br>' + r.failed.map(esc).join('<br>') : '');
}
const resetOnUnplug = [];
vd.on('device', () => { if (!connected()) resetOnUnplug.forEach((f) => f()); });

// ------------------------------------------------------------------ 1. 体检
let HC = { res: null, busy: false };
resetOnUnplug.push(() => { HC = { res: null, busy: false }; });
const STATUS_TAG = { ok: '<span class="tag ok">正常</span>', warn: '<span class="tag warn">建议处理</span>', info: '<span class="tag info">提示</span>' };
PAGES.health = function () {
  const body = $('healthBody');
  if (!needDev(body, '体检')) return;
  if (HC.busy) return;
  if (!HC.res) {
    body.innerHTML = `<div class="card"><h2>给 Kindle 做个体检</h2><p>看看剩余空间、固件、型号、VeraDroid 是不是最新版、根目录有没有会自动升级的系统包、越狱时的占位文件删没删、空间都被谁占了。</p>
      <p class="muted">只读不改。MTP 连接时统计空间要多读一会儿，大约半分钟。</p>
      <div class="btns"><button class="btn big" id="hcGo">开始体检</button></div><div id="hcSt" class="status"></div></div>`;
    $('hcGo').onclick = runHealth;
    return;
  }
  const r = HC.res;
  const warn = r.items.filter((i) => i.status === 'warn').length;
  body.innerHTML = `<div class="card ${warn ? 'warn' : 'ok'}"><div class="row" style="justify-content:space-between"><h2 style="margin:0">${warn ? '有 ' + warn + ' 项建议处理' : '一切正常'}</h2>
    <button class="btn sm ghost" id="hcGo">重新体检</button></div><p class="muted">体检时间：${fmtTime(r.at)}</p></div>
    <div class="card">${r.items.map((it, k) => `<div class="hitem"><div class="t">${esc(it.title)}</div>
      <div><div class="v">${esc(it.value)} ${STATUS_TAG[it.status]}</div><p>${esc(it.text)}</p>${it.breakdown ? usageHtml(it.breakdown) : ''}</div>
      <div>${actionBtn(it, k)}</div></div>`).join('')}</div>`;
  $('hcGo').onclick = runHealth;
  body.querySelectorAll('[data-hact]').forEach((b) => { b.onclick = () => healthAction(b.dataset.hact); });
};
function usageHtml(bd) {
  const max = Math.max(1, ...bd.map((x) => x.size));
  return '<div class="usage">' + bd.map((x) => `<div class="ur"><span>${esc(x.name)}</span><div class="bar"><span style="width:${Math.round(100 * x.size / max)}%"></span></div><span>${x.approx ? '≥ ' : ''}${fmtSize(x.size)}</span></div>`).join('') +
    (bd.some((x) => x.approx) ? '<p class="muted">带 ≥ 的是文件太多没全部统计（MTP 连接时为了快只看了一部分）。</p>' : '') + '</div>';
}
function actionBtn(it) {
  if (!it.action) return '';
  const label = { delBins: '一键删除', delFillers: '一键删除', update: '去更新', pickModel: '去选机型', fixLaunch: '一键写回' }[it.action];
  return label ? `<button class="btn sm ${/^del/.test(it.action) ? 'red' : ''}" data-hact="${it.action}">${label}</button>` : '';
}
async function runHealth() {
  HC.busy = true;
  const body = $('healthBody');
  body.innerHTML = `<div class="card"><p id="hcSt">${SPIN}正在体检…</p></div>`;
  try { HC.res = await call('health:scan'); } catch (e) { HC.busy = false; body.innerHTML = '<div class="card err">体检没做完：' + esc(e.message) + '</div>'; return; }
  HC.busy = false;
  if (PAGE === 'health') PAGES.health();
}
vd.on('health:step', (t) => { const e = $('hcSt'); if (e && HC.busy) e.innerHTML = SPIN + esc(t); });
async function healthAction(a) {
  if (a === 'update') return go('install');
  if (a === 'pickModel') return go('home');
  if (a === 'fixLaunch') {
    try { const r = await call('health:fixLaunch'); toast(r.already ? '书库入口已经在了' : '已写回“VeraDroid 启动”：安全弹出 Kindle 后在书库里就能看到'); } catch (e) { return toast(e.message, true); }
    return runHealth();
  }
  const j = HC.res.junk;
  if (a === 'delBins') {
    if (!(await listModal('删除这些系统升级包？', '删掉后 Kindle 就不会自己装这些升级了。', j.bins.map((b) => b.name + (b.folder ? '（文件夹）' : '　' + fmtSize(b.size))), '删除', true))) return;
    try { const r = await call('jb:removeBins', j.bins.map((b) => b.name)); toast('已删除 ' + r.length + ' 个'); } catch (e) { return toast(e.message, true); }
  } else if (a === 'delFillers') {
    if (!(await listModal('删除越狱占位文件？', '这些是越狱时为了占满空间写的，里面全是 0，没有用处。', j.fillers.map((b) => b.name + '　' + fmtSize(b.size)), '删除', true))) return;
    try { const r = await call('jb:removeFillers'); toast('已删除 ' + r.length + ' 个'); } catch (e) { return toast(e.message, true); }
  }
  runHealth();
}

// ------------------------------------------------------------------ 2. 书库整理
let LIB = { tab: 'list', books: null, loading: false, sort: 'mtime', dir: 'desc', fmt: '', sel: new Set(), dups: null, dupBusy: false, dupSel: new Set(), txt: {}, keepOrig: true };
resetOnUnplug.push(() => { LIB.books = null; LIB.dups = null; LIB.sel.clear(); LIB.dupSel.clear(); LIB.txt = {}; });
const extOf = (n) => { const m = String(n).match(/\.([a-z0-9-]+)$/i); return m ? m[1].toLowerCase() : ''; };
PAGES.library = function () {
  const body = $('libraryBody');
  if (!needDev(body, '整理书库')) return;
  const tabs = [['list', '书库列表'], ['dups', '重复的书'], ['txt', 'TXT 乱码修复']];
  body.innerHTML = '<div class="tabs">' + tabs.map(([k, n]) => `<button data-ltab="${k}" class="${LIB.tab === k ? 'on' : ''}">${n}</button>`).join('') + '</div><div id="libInner"></div>';
  body.querySelectorAll('[data-ltab]').forEach((b) => { b.onclick = () => { LIB.tab = b.dataset.ltab; PAGES.library(); }; });
  if (!LIB.books && !LIB.loading) { loadLib(); return; }
  if (LIB.loading) { $('libInner').innerHTML = `<div class="card">${SPIN}正在读取书库…（MTP 模式书多的话要等一会儿）</div>`; return; }
  if (LIB.tab === 'list') drawLibList();
  else if (LIB.tab === 'dups') drawDups();
  else drawTxt();
};
async function loadLib() {
  LIB.loading = true; PAGES.library();
  try { LIB.books = await call('lib:list'); } catch (e) { LIB.loading = false; $('libInner').innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; }
  LIB.loading = false;
  LIB.sel.clear();
  if (PAGE === 'library') PAGES.library();
}
function sortedBooks() {
  const m = LIB.dir === 'asc' ? 1 : -1;
  const f = { size: (a, b) => a.size - b.size, mtime: (a, b) => (a.mtime || 0) - (b.mtime || 0), ext: (a, b) => extOf(a.name).localeCompare(extOf(b.name)) || a.name.localeCompare(b.name, 'zh-CN'), name: (a, b) => a.name.localeCompare(b.name, 'zh-CN') }[LIB.sort];
  return LIB.books.filter((b) => !LIB.fmt || extOf(b.name) === LIB.fmt).slice().sort((a, b) => m * f(a, b));
}
function drawLibList() {
  const inner = $('libInner');
  const stats = {};
  for (const b of LIB.books) { const e = extOf(b.name); stats[e] = stats[e] || { n: 0, s: 0 }; stats[e].n++; stats[e].s += b.size; }
  const list = sortedBooks();
  const total = LIB.books.reduce((a, b) => a + b.size, 0);
  inner.innerHTML = `<div class="card"><div class="row" style="justify-content:space-between"><div><b>${LIB.books.length}</b> 本，共 ${fmtSize(total)} <span class="muted">${Object.keys(stats).sort().map((e) => e + ' ' + stats[e].n).join(' · ')}</span></div><button class="btn sm ghost" id="libReload">刷新</button></div>
    <div class="row" style="margin-top:10px">排序 <select id="libSort"><option value="mtime">时间</option><option value="size">大小</option><option value="ext">格式</option><option value="name">书名</option></select>
    <select id="libDir"><option value="desc">从大到小 / 新到旧</option><option value="asc">从小到大 / 旧到新</option></select>
    只看 <select id="libFmt"><option value="">全部格式</option>${Object.keys(stats).sort().map((e) => `<option value="${esc(e)}">${esc(e)}（${stats[e].n}）</option>`).join('')}</select></div>
    <div class="btns"><button class="btn red" id="libDel" ${LIB.sel.size ? '' : 'disabled'}>删除选中的 ${LIB.sel.size || ''} 本</button><button class="btn ghost sm" id="libAll">全选当前列表</button><button class="btn ghost sm" id="libNone">全不选</button></div></div>
    <div class="card"><table><tr><th style="width:30px"></th><th>书</th><th style="width:60px">格式</th><th style="width:90px">大小</th><th style="width:150px">时间</th></tr>
    ${list.map((b) => `<tr><td><input type="checkbox" data-lp="${esc(b.path)}" ${LIB.sel.has(b.path) ? 'checked' : ''}></td><td class="name">${esc(b.name)}${b.path.split('/').length > 2 ? '<br><span class="muted">' + esc(b.path.replace(/^documents\//, '')) + '</span>' : ''}</td><td>${esc(extOf(b.name))}</td><td>${fmtSize(b.size)}</td><td>${b.mtime ? fmtTime(b.mtime * 1000) : ''}</td></tr>`).join('')}</table>
    ${list.length ? '' : '<p class="muted">没有书。</p>'}</div>`;
  $('libSort').value = LIB.sort; $('libDir').value = LIB.dir; $('libFmt').value = LIB.fmt;
  $('libSort').onchange = (e) => { LIB.sort = e.target.value; drawLibList(); };
  $('libDir').onchange = (e) => { LIB.dir = e.target.value; drawLibList(); };
  $('libFmt').onchange = (e) => { LIB.fmt = e.target.value; drawLibList(); };
  $('libReload').onclick = loadLib;
  $('libAll').onclick = () => { list.forEach((b) => LIB.sel.add(b.path)); drawLibList(); };
  $('libNone').onclick = () => { LIB.sel.clear(); drawLibList(); };
  inner.querySelectorAll('[data-lp]').forEach((c) => { c.onchange = () => { if (c.checked) LIB.sel.add(c.dataset.lp); else LIB.sel.delete(c.dataset.lp); const d = $('libDel'); d.disabled = !LIB.sel.size; d.textContent = '删除选中的 ' + (LIB.sel.size || '') + ' 本'; }; });
  $('libDel').onclick = () => deleteBooks(Array.from(LIB.sel));
}
async function deleteBooks(paths) {
  if (!paths.length) return;
  const by = new Map(LIB.books.map((b) => [b.path, b]));
  const lines = paths.map((p) => p.replace(/^documents\//, '') + '　' + fmtSize((by.get(p) || {}).size));
  if (!(await listModal('从 Kindle 上删除这些书？', '删了就没了（同名的 .sdr 阅读记录文件夹一起删）。电脑上的文件不受影响。', lines, '删除', true))) return;
  try {
    const r = await call('lib:delete', paths);
    toast('已删除 ' + r.deleted.length + ' 本' + (r.failed.length ? '，' + r.failed.length + ' 本没删成' : ''), !!r.failed.length);
    if (r.failed.length) await modal('有的没删成', '<div class="flist">' + r.failed.map((x) => '<div>' + esc(x) + '</div>').join('') + '</div>', [['知道了', true]]);
  } catch (e) { toast(e.message, true); }
  LIB.dups = null; LIB.dupSel.clear();
  loadLib();
}
function drawDups() {
  const inner = $('libInner');
  if (LIB.dupBusy) { inner.innerHTML = `<div class="card"><p id="dupSt">${SPIN}正在查找…</p></div>`; return; }
  if (!LIB.dups) {
    inner.innerHTML = `<div class="card"><h2>找重复的书</h2><p>两种情况：<b>内容完全一样</b>（大小和内容都相同，会默认勾上多出来的那几份），和<b>同名不同格式</b>（比如 三体.epub 和 三体.azw3，不默认勾，你自己挑）。</p>
      <p class="muted">要把大小相同的书读一遍来比对，书多的话要等一会儿。</p><div class="btns"><button class="btn big" id="dupGo">开始查找</button></div></div>`;
    $('dupGo').onclick = async () => {
      LIB.dupBusy = true; drawDups();
      try { LIB.dups = await call('lib:dups'); } catch (e) { toast(e.message, true); }
      LIB.dupBusy = false;
      LIB.dupSel = new Set();
      if (LIB.dups) for (const g of LIB.dups.groups) for (const it of g.items) if (it.suggest) LIB.dupSel.add(it.path);
      if (PAGE === 'library' && LIB.tab === 'dups') drawDups();
    };
    return;
  }
  const gs = LIB.dups.groups;
  inner.innerHTML = `<div class="card"><div class="row" style="justify-content:space-between"><div>查了 ${LIB.dups.total} 本，找到 <b>${gs.length}</b> 组可能重复</div><button class="btn sm ghost" id="dupAgain">重新查找</button></div>
    <div class="btns"><button class="btn red" id="dupDel" ${LIB.dupSel.size ? '' : 'disabled'}>删除勾选的 ${LIB.dupSel.size || ''} 本</button></div></div>
    ${gs.map((g) => `<div class="dupg"><h3>${g.reason === 'same' ? '内容完全一样' : '同名不同格式 / 版本'}</h3>
      ${g.items.map((it) => `<label class="row"><input type="checkbox" data-dp="${esc(it.path)}" ${LIB.dupSel.has(it.path) ? 'checked' : ''}><span class="name">${esc(it.path.replace(/^documents\//, ''))}</span><span class="muted">${fmtSize(it.size)} · ${it.mtime ? fmtTime(it.mtime * 1000) : ''}</span></label>`).join('')}</div>`).join('')}
    ${gs.length ? '' : '<div class="card ok">没有重复的书。</div>'}`;
  $('dupAgain').onclick = () => { LIB.dups = null; drawDups(); };
  inner.querySelectorAll('[data-dp]').forEach((c) => { c.onchange = () => { if (c.checked) LIB.dupSel.add(c.dataset.dp); else LIB.dupSel.delete(c.dataset.dp); drawDups(); }; });
  $('dupDel').onclick = () => {
    // 防手滑：一组里不能全删
    for (const g of gs) if (g.reason === 'same' && g.items.every((it) => LIB.dupSel.has(it.path))) return toast('有一组“内容完全一样”的书全勾上了，至少留一份', true);
    deleteBooks(Array.from(LIB.dupSel));
  };
}
vd.on('lib:step', (s) => { const e = $('dupSt'); if (e && LIB.dupBusy) e.innerHTML = SPIN + '正在比对第 ' + (s.i + 1) + ' / ' + s.n + ' 本：' + esc(s.t.replace(/^正在比对 documents\//, '')); });
function drawTxt() {
  const inner = $('libInner');
  const txts = LIB.books.filter((b) => /\.txt$/i.test(b.name));
  inner.innerHTML = `<div class="card"><h2>从电脑传 TXT（自动转码）</h2><p>选电脑上的 TXT，自动认出 GBK / GB18030 / Big5 / UTF-16，转成 UTF-8 再传进 Kindle。电脑上的原文件不动。</p>
      <div class="btns"><button class="btn" id="txtLocal">选择 TXT…</button></div><div id="txtLocalSt" class="status"></div></div>
    <div class="card"><div class="row" style="justify-content:space-between"><h2 style="margin:0">Kindle 上的 TXT（${txts.length}）</h2><button class="btn sm ghost" id="txtAll" ${txts.length ? '' : 'disabled'}>全部检查</button></div>
      <label class="row" style="margin-top:8px"><input type="checkbox" id="txtKeep" ${LIB.keepOrig ? 'checked' : ''}>修复前把原文件改名留一份（书名.txt.orig，Kindle 书库不会显示它）</label>
      <table><tr><th>书</th><th style="width:170px">编码</th><th style="width:90px"></th></tr>
      ${txts.map((b) => { const c = LIB.txt[b.path]; return `<tr><td class="name">${esc(b.path.replace(/^documents\//, ''))}<br><span class="muted">${fmtSize(b.size)}</span>${c && c.preview ? '<div class="pre">' + esc(c.preview) + '</div>' : ''}</td>
        <td>${c ? (c.err ? '<span class="status err">' + esc(c.err) + '</span>' : esc(c.label) + (c.needsFix ? ' <span class="tag warn">要转</span>' : ' <span class="tag ok">不用转</span>')) : '<span class="muted">没检查</span>'}</td>
        <td>${c && c.needsFix ? `<button class="btn sm" data-tfix="${esc(b.path)}">修复</button>` : `<button class="btn sm ghost" data-tchk="${esc(b.path)}">检查</button>`}</td></tr>`; }).join('')}</table>
      ${txts.length ? '' : '<p class="muted">documents 里没有 TXT。</p>'}<div id="txtSt" class="status"></div></div>`;
  $('txtKeep').onchange = (e) => { LIB.keepOrig = e.target.checked; };
  inner.querySelectorAll('[data-tchk]').forEach((b) => { b.onclick = () => txtCheck([b.dataset.tchk]); });
  inner.querySelectorAll('[data-tfix]').forEach((b) => { b.onclick = () => txtFix(b.dataset.tfix); });
  $('txtAll').onclick = () => txtCheck(txts.map((b) => b.path));
  $('txtLocal').onclick = txtLocal;
}
async function txtCheck(paths) {
  for (let i = 0; i < paths.length; i++) {
    st('txtSt', '', SPIN + '正在检查 ' + (i + 1) + ' / ' + paths.length + '…');
    try { LIB.txt[paths[i]] = await call('txt:check', paths[i]); } catch (e) { LIB.txt[paths[i]] = { err: e.message }; }
  }
  if (PAGE === 'library' && LIB.tab === 'txt') drawTxt();
}
async function txtFix(p) {
  const c = LIB.txt[p];
  const name = p.replace(/^documents\//, '');
  const lines = LIB.keepOrig ? [{ text: '改名：' + name + ' → ' + name + '.orig（原文件留着）' }, { text: '新写：' + name + '（UTF-8）' }] : [{ text: '覆盖：' + name + '（转成 UTF-8，原文件不留）', cls: 'ow' }];
  if (!(await listModal('把这本 TXT 转成 UTF-8？', '认出来是 <b>' + esc(c.label) + '</b>。转换后大概是这样：<div class="pre">' + esc(c.preview) + '</div>', lines, '修复', !LIB.keepOrig))) return;
  st('txtSt', '', SPIN + '正在修复…');
  try {
    const r = await call('txt:fix', p, LIB.keepOrig);
    delete LIB.txt[p];
    st('txtSt', 'ok', r.changed ? '修好了。' + (r.orig ? '原文件改名为 ' + esc(r.orig.replace(/^documents\//, '')) + '。' : '') + 'Kindle 可能要拔线后重新打开这本书。' : '本来就不用转。');
    LIB.books = null; loadLib();
  } catch (e) { st('txtSt', 'err', esc(e.message)); }
}
async function txtLocal() {
  let list;
  try { list = await call('txt:pickLocal'); } catch (e) { return toast(e.message, true); }
  if (!list.length) return;
  const lines = list.map((f) => f.name + '　' + f.label + (f.needsFix ? ' → UTF-8' : '（不用转）'));
  if (!(await listModal('把这些 TXT 传进 Kindle 的 documents？', '会自动转成 UTF-8。第一本转出来大概是：<div class="pre">' + esc(list[0].preview) + '</div>', lines, '传到 Kindle'))) return;
  st('txtLocalSt', '', SPIN + '正在传…');
  try { const r = await call('txt:uploadFixed', list.map((f) => f.path)); st('txtLocalSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已传')); loadLib(); } catch (e) { st('txtLocalSt', 'err', esc(e.message)); }
}

// ------------------------------------------------------------------ 3. 笔记导出
let NT = { peek: null, loading: false };
resetOnUnplug.push(() => { NT = { peek: null, loading: false }; });
PAGES.notes = async function () {
  const body = $('notesBody');
  if (!needDev(body, '导出笔记')) return;
  if (!NT.peek) {
    if (NT.loading) return;
    NT.loading = true;
    body.innerHTML = `<div class="card">${SPIN}正在看 Kindle 上有哪些笔记…</div>`;
    try { NT.peek = await call('notes:peek'); } catch (e) { NT.loading = false; body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; }
    NT.loading = false;
    if (PAGE !== 'notes') return;
  }
  const p = NT.peek;
  const n = p.books.reduce((a, b) => a + b.count, 0);
  body.innerHTML = `<div class="card"><h2>把标注和笔记导出到电脑</h2>
    <p>每本书一个 Markdown 文件（书名、作者、位置、时间、标注 / 笔记），用记事本、Typora、Obsidian 都能打开。</p>
    <dl class="kv"><dt>Kindle 标注</dt><dd>${p.hasClippings ? p.books.length + ' 本书，' + n + ' 条' : '没有（documents/My Clippings.txt 不存在）'}</dd>
    <dt>VeraDroid 笔记</dt><dd>${p.vdNotes.length ? p.vdNotes.length + ' 本书' : '没找到'}<br><span class="muted">VeraDroid 自带阅读器的笔记在 system/veradroid/data/media/0/VeraDroid/notes（阅读器里点“导出”后才有）。</span></dd></dl>
    <div class="btns"><button class="btn big" id="ntGo" ${p.books.length || p.vdNotes.length ? '' : 'disabled'}>导出到电脑…</button><button class="btn ghost" id="ntRe">刷新</button></div><div id="ntSt" class="status"></div></div>
    ${p.books.length ? '<div class="card"><h2>有标注的书</h2><table><tr><th>书</th><th>作者</th><th style="width:70px">条数</th></tr>' + p.books.map((b) => `<tr><td class="name">${esc(b.title)}</td><td>${esc(b.author)}</td><td>${b.count}</td></tr>`).join('') + '</table></div>' : ''}`;
  $('ntRe').onclick = () => { NT.peek = null; PAGES.notes(); };
  $('ntGo').onclick = async () => {
    st('ntSt', '', SPIN + '正在导出…');
    try {
      const r = await call('notes:export');
      if (!r) return st('ntSt', '', '');
      st('ntSt', 'ok', `导出了 ${r.books} 本书的 Kindle 标注、${r.vdNotes} 本书的 VeraDroid 笔记，放在：<br><code>${esc(r.dir)}</code> <a id="ntOpen">打开文件夹</a>`);
      $('ntOpen').onclick = () => call('open:path', r.dir);
    } catch (e) { st('ntSt', 'err', esc(e.message)); }
  };
};

// ------------------------------------------------------------------ 4. 词典
let DC = { list: null, loading: false, pending: null };
resetOnUnplug.push(() => { DC = { list: null, loading: false, pending: null }; });
PAGES.dict = async function () {
  const body = $('dictBody');
  if (!needDev(body, '管理词典')) return;
  if (!DC.list) {
    if (DC.loading) return;
    DC.loading = true;
    body.innerHTML = `<div class="card">${SPIN}正在读取 documents/dict…</div>`;
    try { DC.list = await call('dict:list'); } catch (e) { DC.loading = false; body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; }
    DC.loading = false;
    if (PAGE !== 'dict') return;
  }
  body.innerHTML = `<div class="card"><h2>添加 StarDict 词典</h2><p>VeraDroid 自带阅读器长按查词用的词典。每本词典是同名的 <code>.ifo</code> + <code>.idx</code> + <code>.dict</code>（或 <code>.dict.dz</code>）几个文件，会放到 <code>documents/dict/词典名/</code>。</p>
      <p class="muted">可以选解压好的文件夹，也可以直接选 .zip / .tar.gz / .tgz / .tar.bz2。</p>
      <div class="btns"><button class="btn" id="dcFolder">选文件夹…</button><button class="btn ghost" id="dcFile">选压缩包…</button></div><div id="dcSt" class="status"></div><div id="dcPending"></div></div>
    <div class="card"><div class="row" style="justify-content:space-between"><h2 style="margin:0">Kindle 上的词典（${DC.list.length}）</h2><button class="btn sm ghost" id="dcRe">刷新</button></div>
      <table><tr><th>词典</th><th style="width:100px">词条</th><th style="width:90px">大小</th><th style="width:60px"></th></tr>
      ${DC.list.map((d, i) => `<tr><td class="name"><b>${esc(d.bookname)}</b>${d.ok ? '' : ' <span class="tag warn">文件不全</span>'}<br><span class="muted">${esc((d.folder || d.base).replace(/^documents\//, ''))}</span></td><td>${d.wordcount || ''}</td><td>${fmtSize(d.size)}</td><td><button class="btn sm red" data-ddel="${i}">删除</button></td></tr>`).join('')}</table>
      ${DC.list.length ? '' : '<p class="muted">还没有词典。</p>'}</div>`;
  $('dcRe').onclick = () => { DC.list = null; PAGES.dict(); };
  $('dcFolder').onclick = () => dictPick('folder');
  $('dcFile').onclick = () => dictPick('file');
  body.querySelectorAll('[data-ddel]').forEach((b) => {
    b.onclick = async () => {
      const d = DC.list[+b.dataset.ddel];
      const lines = d.folder ? [d.folder + '/（整个文件夹）'] : d.files;
      if (!(await listModal('删除词典「' + esc(d.bookname) + '」？', '', lines, '删除', true))) return;
      try { await call('dict:delete', d); toast('已删除'); } catch (e) { toast(e.message, true); }
      DC.list = null; PAGES.dict();
    };
  });
  drawDictPending();
};
async function dictPick(kind) {
  st('dcSt', '', SPIN + '正在读取、校验…');
  try { DC.pending = await call('dict:pick', kind); st('dcSt', '', ''); } catch (e) { DC.pending = null; st('dcSt', 'err', esc(e.message)); }
  drawDictPending();
}
function drawDictPending() {
  const box = $('dcPending'); if (!box) return;
  const p = DC.pending;
  if (!p) { box.innerHTML = ''; return; }
  const good = p.filter((d) => d.ok);
  box.innerHTML = '<table style="margin-top:10px"><tr><th>找到的词典</th><th style="width:100px">词条</th><th style="width:90px">大小</th></tr>' +
    p.map((d) => `<tr><td class="name"><b>${esc(d.bookname)}</b> ${d.ok ? '<span class="tag ok">完整</span>' : '<span class="tag warn">不能用</span>'}<br><span class="muted">${esc(d.files.join('、'))}</span>${d.problems.length ? '<br><span class="status err">' + d.problems.map(esc).join('；') + '</span>' : ''}</td><td>${d.wordcount}</td><td>${fmtSize(d.size)}</td></tr>`).join('') +
    `</table><div class="btns"><button class="btn" id="dcInstall" ${good.length ? '' : 'disabled'}>把 ${good.length} 本放进 Kindle</button></div>`;
  $('dcInstall').onclick = async () => {
    const lines = [];
    for (const d of good) for (const f of d.files) lines.push('documents/dict/' + d.folder + '/' + f);
    if (!(await listModal('写入这些文件？', '同名的会被覆盖。', lines, '写入'))) return;
    st('dcSt', '', SPIN + '正在写入…');
    try {
      const r = await call('dict:install', good.map((d) => d.id));
      st('dcSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已放好') + '<br><span class="muted">在 VeraDroid 阅读器里长按一个词就能查。</span>');
      DC.pending = null; DC.list = null; PAGES.dict();
    } catch (e) { st('dcSt', 'err', esc(e.message)); }
  };
}

// ------------------------------------------------------------------ 5. 屏保
let SV = { list: null, loading: false, res: null, picked: [], cur: 0, opts: { mode: 'cover', rotate: 0, brightness: 0, contrast: 1 }, wh: '', sel: new Set(), making: false };
resetOnUnplug.push(() => { SV.list = null; SV.res = null; SV.sel.clear(); });
PAGES.saver = async function () {
  const body = $('saverBody');
  if (!needDev(body, '做屏保')) return;
  if (!SV.res) { try { SV.res = await call('saver:res'); } catch (e) { body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; } }
  if (!SV.wh) SV.wh = SV.res.res.w + 'x' + SV.res.res.h;
  const i = DEV.info || {};
  const resOpts = [[SV.res.res.w, SV.res.res.h]].concat(SV.res.common).filter((r, k, a) => a.findIndex((x) => x[0] === r[0] && x[1] === r[1]) === k);
  const svDir = i.full ? 'veradroid/screensaver' : (i.mini ? 'veradroid-mini/screensaver' : 'veradroid/screensaver');
  SV.dir = svDir;
  body.innerHTML = `${(i.full || i.mini) ? '' : '<div class="card warn">这台 Kindle 还没装 VeraDroid。这里做的屏保放在 <code>veradroid/screensaver</code>，只有 VeraDroid 会用。</div>'}
  <div class="card"><h2>做屏保</h2><p>选几张图片，自动裁成 Kindle 屏幕的尺寸、转成灰度，放进 <code>${svDir}/</code>${i.full && i.mini ? '（Mini 的文件夹里也放一份）' : ''}。</p>
    <div class="opts">
      <span>屏幕尺寸</span><div><select id="svRes">${resOpts.map((r) => `<option value="${r[0]}x${r[1]}">${r[0]} x ${r[1]}</option>`).join('')}</select>
        <span class="muted">${SV.res.res.sure ? '（' + esc(SV.res.model.name) + ' 的分辨率）' : '（认不准你的机型，请按 Kindle 屏幕选；常见：KT5/PW4 1072x1448，PW5 1236x1648，PW6/Oasis 1264x1680）'}</span></div>
      <span>摆放</span><div><label><input type="radio" name="svMode" value="cover" ${SV.opts.mode === 'cover' ? 'checked' : ''}>居中铺满（多的裁掉）</label>　<label><input type="radio" name="svMode" value="contain" ${SV.opts.mode === 'contain' ? 'checked' : ''}>完整显示（补白边）</label></div>
      <span>旋转</span><div><select id="svRot"><option value="0">不转</option><option value="90">顺时针 90°</option><option value="180">180°</option><option value="270">逆时针 90°</option></select> <span class="muted">横着的照片可以转一下</span></div>
      <span>亮度</span><div class="row"><input type="range" id="svBri" min="-0.3" max="0.3" step="0.05" value="${SV.opts.brightness}"><span id="svBriV">${SV.opts.brightness}</span></div>
      <span>对比度</span><div class="row"><input type="range" id="svCon" min="0.7" max="1.6" step="0.05" value="${SV.opts.contrast}"><span id="svConV">${SV.opts.contrast}</span></div>
    </div>
    <div class="btns"><button class="btn ghost" id="svPick">选择图片…</button><button class="btn" id="svMake" ${SV.picked.length ? '' : 'disabled'}>做好写进 Kindle（${SV.picked.length} 张）</button></div>
    <div id="svSt" class="status"></div>
    <div id="svPrev" class="row" style="align-items:flex-start;margin-top:10px"></div></div>
  <div class="card"><div class="row" style="justify-content:space-between"><h2 style="margin:0">Kindle 上的屏保</h2><div class="row"><button class="btn sm red" id="svDel" ${SV.sel.size ? '' : 'disabled'}>删除选中的 ${SV.sel.size || ''} 张</button><button class="btn sm ghost" id="svRe">刷新</button></div></div><div id="svList"></div></div>`;
  $('svRes').value = SV.wh;
  $('svRot').value = String(SV.opts.rotate);
  $('svRes').onchange = (e) => { SV.wh = e.target.value; previewSaver(); };
  body.querySelectorAll('[name=svMode]').forEach((r) => { r.onchange = () => { SV.opts.mode = r.value; previewSaver(); }; });
  $('svRot').onchange = (e) => { SV.opts.rotate = +e.target.value; previewSaver(); };
  $('svBri').oninput = (e) => { SV.opts.brightness = +e.target.value; $('svBriV').textContent = e.target.value; };
  $('svBri').onchange = previewSaver;
  $('svCon').oninput = (e) => { SV.opts.contrast = +e.target.value; $('svConV').textContent = e.target.value; };
  $('svCon').onchange = previewSaver;
  $('svPick').onclick = async () => { const p = await call('saver:pick'); if (p.length) { SV.picked = p; SV.cur = 0; PAGES.saver(); } };
  $('svMake').onclick = makeSavers;
  $('svRe').onclick = () => { SV.list = null; loadSavers(); };
  $('svDel').onclick = deleteSavers;
  previewSaver();
  if (!SV.list) loadSavers(); else drawSavers();
};
function svOpts() { const [w, h] = SV.wh.split('x').map(Number); return Object.assign({ w, h }, SV.opts); }
let svPrevSeq = 0;
async function previewSaver() {
  const box = $('svPrev'); if (!box) return;
  if (!SV.picked.length) { box.innerHTML = ''; return; }
  const seq = ++svPrevSeq;
  box.innerHTML = `<div>${SPIN}正在生成预览…</div>`;
  try {
    const url = await call('saver:preview', SV.picked[SV.cur], svOpts());
    if (seq !== svPrevSeq || !$('svPrev')) return;
    box.innerHTML = `<img class="preview" src="${url}"><div><b>预览</b>（第 ${SV.cur + 1} / ${SV.picked.length} 张）<br><span class="muted">${esc(SV.picked[SV.cur].split(/[\\/]/).pop())}</span>
      <div class="btns"><button class="btn sm ghost" id="svPrevP" ${SV.cur ? '' : 'disabled'}>上一张</button><button class="btn sm ghost" id="svPrevN" ${SV.cur < SV.picked.length - 1 ? '' : 'disabled'}>下一张</button></div></div>`;
    $('svPrevP').onclick = () => { SV.cur--; previewSaver(); };
    $('svPrevN').onclick = () => { SV.cur++; previewSaver(); };
  } catch (e) { if (seq === svPrevSeq) box.innerHTML = '<div class="status err">' + esc(e.message) + '</div>'; }
}
async function loadSavers() {
  if (SV.loading) return;
  SV.loading = true;
  const l = $('svList'); if (l) l.innerHTML = `<p class="muted">${SPIN}正在读取…</p>`;
  try { SV.list = await call('saver:list'); } catch (e) { SV.list = null; if ($('svList')) $('svList').innerHTML = '<p class="status err">' + esc(e.message) + '</p>'; }
  SV.loading = false;
  SV.sel.clear();
  drawSavers();
}
function drawSavers() {
  const l = $('svList'); if (!l || !SV.list) return;
  if (!SV.list.length) { l.innerHTML = '<p class="muted">还没有屏保图片。</p>'; return; }
  l.innerHTML = '<div class="thumbs">' + SV.list.map((s) => `<div class="thumb">${s.thumb ? `<img src="${s.thumb}">` : '<img>'}<label><input type="checkbox" data-sv="${esc(s.name)}" ${SV.sel.has(s.name) ? 'checked' : ''}> ${esc(s.name)}</label>${fmtSize(s.size)}</div>`).join('') + '</div>';
  l.querySelectorAll('[data-sv]').forEach((c) => { c.onchange = () => { if (c.checked) SV.sel.add(c.dataset.sv); else SV.sel.delete(c.dataset.sv); const d = $('svDel'); d.disabled = !SV.sel.size; d.textContent = '删除选中的 ' + (SV.sel.size || '') + ' 张'; }; });
}
async function makeSavers() {
  const o = svOpts();
  const lines = SV.picked.map((p, i) => p.split(/[\\/]/).pop() + ' → ' + (SV.dir || 'veradroid/screensaver') + '/saver-…-' + (i + 1) + '.png');
  if (!(await listModal('写入这些屏保？', `每张做成 ${o.w} x ${o.h} 的灰度 PNG。`, lines, '写入 Kindle'))) return;
  st('svSt', '', SPIN + '正在做…');
  try {
    const r = await call('saver:make', SV.picked, o);
    st('svSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已写入') + (r.done.length ? '<br><span class="muted">在 VeraDroid 的“设置 → 屏保”里可以选轮换或只用一张。</span>' : ''));
    SV.picked = []; SV.list = null;
    const b = $('svMake'); if (b) { b.disabled = true; b.textContent = '做好写进 Kindle（0 张）'; }
    previewSaver(); loadSavers();
  } catch (e) { st('svSt', 'err', esc(e.message)); }
}
vd.on('saver:step', (s) => { st('svSt', '', SPIN + '正在做第 ' + (s.i + 1) + ' / ' + s.n + ' 张：' + esc(s.name)); });
async function deleteSavers() {
  const names = Array.from(SV.sel);
  if (!(await listModal('删除这些屏保？', '', names.map((n) => (SV.dir || 'veradroid/screensaver') + '/' + n), '删除', true))) return;
  try { const r = await call('saver:delete', names); toast('已删除 ' + r.length + ' 张'); } catch (e) { toast(e.message, true); }
  SV.list = null; loadSavers();
}

// ------------------------------------------------------------------ 6. 字体
let FT = { list: null, loading: false, where: 'vd' };
resetOnUnplug.push(() => { FT.list = null; });
const FONT_WHERE = { vd: '给 VeraDroid 的应用用（veradroid/fonts，应用里选字体）', kindle: '给 Kindle 自带阅读器用（fonts，越狱后的自定义字体）' };
PAGES.fonts = async function () {
  const body = $('fontsBody');
  if (!needDev(body, '管理字体')) return;
  if (!FT.list) {
    if (FT.loading) return;
    FT.loading = true;
    body.innerHTML = `<div class="card">${SPIN}正在读取字体…</div>`;
    try { FT.list = await call('font:list'); } catch (e) { FT.loading = false; body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; }
    FT.loading = false;
    if (PAGE !== 'fonts') return;
  }
  const group = (w) => FT.list.filter((f) => f.where === w);
  body.innerHTML = `<div class="card"><h2>添加字体</h2><p>支持 TTF / OTF / TTC。放到哪：</p>
    ${Object.keys(FONT_WHERE).map((k) => `<label class="row"><input type="radio" name="ftW" value="${k}" ${FT.where === k ? 'checked' : ''}>${FONT_WHERE[k]}</label>`).join('')}
    <p class="muted">放进 VeraDroid 的字体在应用里（比如微信读书、阅读器）的字体设置里选；Kindle 自带阅读器的字体要越狱后才认，放好后重启 Kindle。</p>
    <div class="btns"><button class="btn" id="ftAdd">选择字体文件…</button></div><div id="ftSt" class="status"></div></div>
    ${['vd', 'kindle'].map((w) => `<div class="card"><h2>${w === 'vd' ? 'VeraDroid 字体（veradroid/fonts）' : 'Kindle 字体（fonts）'}</h2>
      <table><tr><th>字体</th><th style="width:90px">大小</th><th style="width:60px"></th></tr>${group(w).map((f) => `<tr><td class="name">${esc(f.path.replace(/^(veradroid\/fonts|fonts)\//, ''))}</td><td>${fmtSize(f.size)}</td><td><button class="btn sm red" data-fdel="${esc(f.path)}">删除</button></td></tr>`).join('')}</table>
      ${group(w).length ? '' : '<p class="muted">还没有。</p>'}</div>`).join('')}`;
  body.querySelectorAll('[name=ftW]').forEach((r) => { r.onchange = () => { FT.where = r.value; }; });
  body.querySelectorAll('[data-fdel]').forEach((b) => {
    b.onclick = async () => {
      if (!(await listModal('删除这个字体？', '', [b.dataset.fdel], '删除', true))) return;
      try { await call('font:delete', [b.dataset.fdel]); toast('已删除'); } catch (e) { toast(e.message, true); }
      FT.list = null; PAGES.fonts();
    };
  });
  $('ftAdd').onclick = async () => {
    const files = await call('font:pick');
    if (!files.length) return;
    const dir = FT.where === 'kindle' ? 'fonts/' : 'veradroid/fonts/';
    const have = new Set(FT.list.map((f) => f.path.toLowerCase()));
    const lines = files.map((f) => ({ text: dir + f.name + '　' + fmtSize(f.size) + (have.has((dir + f.name).toLowerCase()) ? '（覆盖同名）' : ''), cls: have.has((dir + f.name).toLowerCase()) ? 'ow' : '' }));
    if (!(await listModal('写入这些字体？', '', lines, '写入'))) return;
    st('ftSt', '', SPIN + '正在写入…');
    try { const r = await call('font:add', files.map((f) => f.path), FT.where); st('ftSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已添加')); FT.list = null; setTimeout(() => { if (PAGE === 'fonts') PAGES.fonts(); }, 1200); } catch (e) { st('ftSt', 'err', esc(e.message)); }
  };
};

// ------------------------------------------------------------------ 7. 应用
let AP = { list: null, loading: false, wifi: null };
resetOnUnplug.push(() => { AP.list = null; });
PAGES.apps = async function () {
  const body = $('appsBody');
  try { AP.wifi = await call('app:wifiState'); } catch (_) { AP.wifi = null; }
  if (PAGE !== 'apps') return;
  const wifiCard = `<div class="card"><h2>通过 Wi-Fi 直接装</h2>${AP.wifi
    ? `<p>已经连上 ${esc(AP.wifi.ip)}（无线管理页）。选 APK 直接传给 Kindle 上的 VeraDroid，传完自动安装，不用重启。</p><div class="btns"><button class="btn" id="apWifi">选择 APK，无线安装…</button></div>`
    : '<p>先在 <a data-go="wifi">无线管理</a> 页连上 Kindle（输入 PIN），这里就能不插线直接装。</p>'}<div id="apWSt" class="status"></div></div>`;
  if (!connected()) {
    body.innerHTML = wifiCard + `<div class="card"><h2>用数据线排队安装</h2><p class="muted">插上数据线后，可以把 APK 放进 Kindle，下次启动 VeraDroid 时自动装。</p></div>`;
    bindWifiApk();
    return;
  }
  if (!AP.list) {
    if (AP.loading) return;
    AP.loading = true;
    body.innerHTML = `<div class="card">${SPIN}正在读取…</div>`;
    try { AP.list = await call('app:list'); } catch (e) { AP.loading = false; body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; }
    AP.loading = false;
    if (PAGE !== 'apps') return;
  }
  const i = DEV.info || {};
  body.innerHTML = `<div class="card"><h2>用数据线排队安装</h2><p>把 APK 放进 Kindle 的 <code>veradroid/apps/</code>，<b>下次启动 VeraDroid 时自动安装</b>，装好后文件自动删掉。</p>
    ${i.full ? '' : '<p class="status err">这台 Kindle 还没装 VeraDroid 完整版，装好以后才能用。</p>'}
    <div class="btns"><button class="btn" id="apAdd" ${i.full ? '' : 'disabled'}>选择 APK…</button><button class="btn sm ghost" id="apRe">刷新</button></div><div id="apSt" class="status"></div>
    <h2 style="margin-top:16px">排队中（${AP.list.length}）</h2>
    <table><tr><th>APK</th><th style="width:90px">大小</th><th style="width:150px">放进去的时间</th><th style="width:60px"></th></tr>
    ${AP.list.map((a) => `<tr><td class="name">${esc(a.name)}</td><td>${fmtSize(a.size)}</td><td>${a.mtime ? fmtTime(a.mtime * 1000) : ''}</td><td><button class="btn sm red" data-acan="${esc(a.name)}">取消</button></td></tr>`).join('')}</table>
    ${AP.list.length ? '' : '<p class="muted">没有排队的应用。</p>'}</div>` + wifiCard;
  $('apRe').onclick = () => { AP.list = null; PAGES.apps(); };
  $('apAdd').onclick = async () => {
    const files = await call('app:pick');
    if (!files.length) return;
    if (!(await listModal('放进这些 APK？', '下次启动 VeraDroid 时自动安装。', files.map((f) => 'veradroid/apps/' + f.name + '　' + fmtSize(f.size)), '放进 Kindle'))) return;
    st('apSt', '', SPIN + '正在写入…');
    try { const r = await call('app:add', files.map((f) => f.path)); st('apSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已放进')); AP.list = null; setTimeout(() => { if (PAGE === 'apps') PAGES.apps(); }, 1200); } catch (e) { st('apSt', 'err', esc(e.message)); }
  };
  body.querySelectorAll('[data-acan]').forEach((b) => {
    b.onclick = async () => {
      if (!(await listModal('取消安装（删掉这个 APK）？', '', ['veradroid/apps/' + b.dataset.acan], '删除', true))) return;
      try { await call('app:cancel', [b.dataset.acan]); toast('已取消'); } catch (e) { toast(e.message, true); }
      AP.list = null; PAGES.apps();
    };
  });
  bindWifiApk();
};
function bindWifiApk() {
  const b = $('apWifi'); if (!b) return;
  b.onclick = async () => {
    const files = await call('app:pick');
    if (!files.length) return;
    if (!(await listModal('无线安装这些 APK？', '传到 ' + esc(AP.wifi.ip) + '，VeraDroid 收到后自动安装。', files.map((f) => f.name + '　' + fmtSize(f.size)), '安装'))) return;
    st('apWSt', '', SPIN + '正在传…');
    try { const r = await call('app:wifiInstall', files.map((f) => f.path)); st('apWSt', r.failed.length ? 'err' : 'ok', resultHtml(r, '已传过去') + '<br><span class="muted">安装要几十秒，可以在 Kindle 上看结果。</span>'); }
    catch (e) { st('apWSt', 'err', esc(e.message)); if (e.login) AP.wifi = null; }
  };
}
vd.on('app:step', (s) => { st('apWSt', '', SPIN + '正在传第 ' + (s.i + 1) + ' / ' + s.n + ' 个：' + esc(s.name) + (s.t ? '（' + Math.round(100 * s.s / s.t) + '%）' : '')); });

// ------------------------------------------------------------------ 8. 备份与恢复
let BK = { cats: null, sel: new Set(['clippings', 'progress', 'vdbackup', 'saver', 'fonts', 'dict']), list: null, busy: false, rs: null, rsel: new Set(), conflict: 'skip' };
resetOnUnplug.push(() => { BK.list = null; BK.rs = null; });
PAGES.backup = async function () {
  const body = $('backupBody');
  if (!needDev(body, '备份和恢复')) return;
  if (!BK.cats) { try { BK.cats = await call('backup:cats'); } catch (e) { body.innerHTML = '<div class="card err">' + esc(e.message) + '</div>'; return; } }
  if (BK.busy) return;
  const sum = BK.list && BK.list.summary;
  body.innerHTML = `<div class="card"><h2>备份到电脑</h2><p>勾选要备份的东西，打包成一个 zip 存到电脑（里面带 manifest.json 说明）。只读 Kindle，不改。</p>
    <div class="cats">${BK.cats.map((c) => `<label><input type="checkbox" data-bc="${c.id}" ${BK.sel.has(c.id) ? 'checked' : ''}> <b>${esc(c.name)}</b><small>${esc(c.desc)}</small>${sum && BK.sel.has(c.id) ? ' <span class="muted">— ' + (sum[c.id] ? sum[c.id].count + ' 个，' + fmtSize(sum[c.id].size) : '没有') + '</span>' : ''}</label>`).join('')}</div>
    <div class="btns"><button class="btn ghost" id="bkCount">看看有多少</button><button class="btn" id="bkGo" ${BK.sel.size ? '' : 'disabled'}>开始备份…</button></div>
    <div id="bkSt" class="status">${BK.list ? '一共 ' + BK.list.files.length + ' 个文件，' + fmtSize(BK.list.total) + (BK.list.total > 3.8 * 1073741824 ? '<br><span class="status err">超过 4 GB 了，请少选一些（比如不选“书”）</span>' : '') : ''}</div></div>
  <div class="card"><h2>从备份恢复</h2><p>选一个之前备份的 zip，勾选要写回 Kindle 的东西。</p>
    <div class="btns"><button class="btn ghost" id="rsOpen">选择备份文件…</button></div><div id="rsSt" class="status"></div><div id="rsBox"></div></div>`;
  body.querySelectorAll('[data-bc]').forEach((c) => { c.onchange = () => { if (c.checked) BK.sel.add(c.dataset.bc); else BK.sel.delete(c.dataset.bc); BK.list = null; PAGES.backup(); }; });
  $('bkCount').onclick = async () => { st('bkSt', '', SPIN + '正在统计…'); try { BK.list = await call('backup:list', Array.from(BK.sel)); PAGES.backup(); } catch (e) { st('bkSt', 'err', esc(e.message)); } };
  $('bkGo').onclick = runBackup;
  $('rsOpen').onclick = openRestore;
  drawRestore();
};
async function runBackup() {
  try {
    if (!BK.list) { st('bkSt', '', SPIN + '正在统计…'); BK.list = await call('backup:list', Array.from(BK.sel)); }
    if (!BK.list.files.length) { PAGES.backup(); return st('bkSt', 'err', '勾选的这几类在 Kindle 上都没有文件'); }
    BK.busy = true;
    st('bkSt', '', SPIN + '准备… <a id="bkCancel">取消</a>');
    $('bkCancel').onclick = () => call('backup:cancel');
    const r = await call('backup:create', BK.list.files);
    BK.busy = false;
    if (!r) return PAGES.backup();
    PAGES.backup();
    st('bkSt', r.failed.length ? 'err' : 'ok', `备份好了：${r.count} 个文件，zip ${fmtSize(r.size)}<br><code>${esc(r.path)}</code>` + (r.failed.length ? '<br>没读出来的：<br>' + r.failed.map(esc).join('<br>') : ''));
  } catch (e) { BK.busy = false; PAGES.backup(); st('bkSt', 'err', esc(e.message)); }
}
vd.on('backup:step', (s) => {
  if (BK.busy) st('bkSt', '', SPIN + '第 ' + (s.i + 1) + ' / ' + s.n + ' 个' + (s.total ? '（' + Math.round(100 * s.done / s.total) + '%）' : '') + '：' + esc(s.t.replace(/^正在复制 /, '')) + ' <a id="bkCancel">取消</a>');
  else st('rsSt', '', SPIN + '第 ' + (s.i + 1) + ' / ' + s.n + ' 个：' + esc(s.t.replace(/^正在写回 /, '')));
  const c = $('bkCancel'); if (c) c.onclick = () => call('backup:cancel');
});
async function openRestore() {
  st('rsSt', '', SPIN + '正在读取备份…');
  try {
    const r = await call('backup:open');
    if (!r) return st('rsSt', '', '');
    BK.rs = r; BK.rsel = new Set(Object.keys(r.summary));
    st('rsSt', '', '');
  } catch (e) { BK.rs = null; st('rsSt', 'err', esc(e.message)); }
  drawRestore();
}
function drawRestore() {
  const box = $('rsBox'); if (!box) return;
  const r = BK.rs;
  if (!r) { box.innerHTML = ''; return; }
  const catName = (id) => (BK.cats.find((c) => c.id === id) || {}).name || id;
  const conflicts = r.files.filter((f) => f.exists && BK.rsel.has(f.cat));
  box.innerHTML = `<p class="muted">${esc(r.zip)}<br>备份时间：${r.manifest.created ? fmtTime(Date.parse(r.manifest.created)) : '未知'}${r.manifest.model ? ' · ' + esc(r.manifest.model) : ''}</p>
    <div class="cats">${Object.keys(r.summary).map((c) => { const ex = r.files.filter((f) => f.cat === c && f.exists).length; return `<label><input type="checkbox" data-rc="${c}" ${BK.rsel.has(c) ? 'checked' : ''}> <b>${esc(catName(c))}</b> <span class="muted">${r.summary[c].count} 个，${fmtSize(r.summary[c].size)}${ex ? '，其中 ' + ex + ' 个 Kindle 上已经有同名的' : ''}</span></label>`; }).join('')}</div>
    ${conflicts.length ? `<p>Kindle 上已经有的 ${conflicts.length} 个同名文件：<label><input type="radio" name="rsC" value="skip" ${BK.conflict === 'skip' ? 'checked' : ''}>跳过（保留 Kindle 上的）</label>　<label><input type="radio" name="rsC" value="over" ${BK.conflict === 'over' ? 'checked' : ''}>覆盖（用备份里的）</label></p>` : ''}
    <div class="btns"><button class="btn" id="rsGo" ${BK.rsel.size ? '' : 'disabled'}>写回 Kindle…</button></div>`;
  box.querySelectorAll('[data-rc]').forEach((c) => { c.onchange = () => { if (c.checked) BK.rsel.add(c.dataset.rc); else BK.rsel.delete(c.dataset.rc); drawRestore(); }; });
  box.querySelectorAll('[name=rsC]').forEach((x) => { x.onchange = () => { BK.conflict = x.value; }; });
  $('rsGo').onclick = runRestore;
}
async function runRestore() {
  const r = BK.rs;
  const files = r.files.filter((f) => BK.rsel.has(f.cat));
  const over = BK.conflict === 'over';
  const todo = files.filter((f) => !f.exists || over);
  if (!todo.length) return toast('勾选的文件 Kindle 上都已经有了（选了“跳过”）', true);
  const lines = todo.map((f) => ({ text: (f.exists ? '覆盖：' : '新写：') + f.path + '　' + fmtSize(f.size), cls: f.exists ? 'ow' : '' }));
  const skipped = files.length - todo.length;
  if (!(await listModal('把这些文件写回 Kindle？', skipped ? '另有 ' + skipped + ' 个同名文件跳过不动。' : '', lines, '写回', over && todo.some((f) => f.exists)))) return;
  st('rsSt', '', SPIN + '正在写回…');
  try {
    const res = await call('backup:restore', r.zip, todo.map((f) => ({ path: f.path, overwrite: over })));
    st('rsSt', res.failed.length ? 'err' : 'ok', `写回了 ${res.written.length} 个` + (res.skipped.length ? '，跳过 ' + res.skipped.length + ' 个' : '') + (res.failed.length ? '<br>没成功：<br>' + res.failed.map(esc).join('<br>') : '') +
      (res.written.some((p) => /^documents\/\.vdsync\//.test(p)) ? '<br><span class="muted">阅读进度要在 VeraDroid 阅读器打开对应的书时才生效。</span>' : ''));
    BK.rs = null; drawRestore();
  } catch (e) { st('rsSt', 'err', esc(e.message)); }
}
