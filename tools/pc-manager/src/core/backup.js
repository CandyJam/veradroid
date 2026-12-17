'use strict';
// 备份与恢复：分类规则、manifest、要恢复的文件清单（纯逻辑）+ 一个流式的 zip 读写（不把几 GB 的书一次读进内存）。
// zip 里的路径 = Kindle 根目录下的相对路径（如 documents/三体.epub），根目录放一个 manifest.json。
const fs = require('fs');
const zlib = require('zlib');
const { crc32 } = require('./saver');

const BOOK_EXT = /\.(epub|mobi|azw|azw3|azw4|kfx|kfx-zip|pdf|txt|prc|pdb|doc|docx|rtf|htm|html|cbz|cbr|fb2|umd)$/i;

// 每一类：名字、说明、怎么判断一个路径属于它
const CATS = [
  { id: 'books', name: '书', desc: 'documents 里的书文件（epub / mobi / azw3 / pdf / txt 等）' },
  { id: 'clippings', name: '标注', desc: 'documents/My Clippings.txt（Kindle 自带阅读器的标注和笔记）' },
  { id: 'progress', name: '阅读进度', desc: 'documents/.vdsync（VeraDroid 阅读器的进度同步）' },
  { id: 'vdbackup', name: 'VeraDroid 设置备份', desc: 'veradroid/backup 里的 user-backup-*.tgz' },
  { id: 'saver', name: '屏保', desc: 'veradroid/screensaver 里的图片' },
  { id: 'fonts', name: '字体', desc: 'veradroid/fonts 和 fonts（Kindle 自带阅读器的字体）' },
  { id: 'dict', name: '词典', desc: 'documents/dict 里的 StarDict 词典' },
];
const CAT_IDS = CATS.map((c) => c.id);

/** 路径 → 分类 id（不属于任何一类返回 ''）。恢复时也用它挡住 zip 里乱七八糟的路径 */
function categoryOf(rel) {
  const p = String(rel || '');
  if (!p || p.startsWith('/') || /(^|\/)\.\.(\/|$)/.test(p) || /\\/.test(p) || /[\x00-\x1f]/.test(p)) return '';
  const low = p.toLowerCase();
  if (low === 'documents/my clippings.txt') return 'clippings';
  if (low.startsWith('documents/.vdsync/')) return 'progress';
  if (low.startsWith('documents/dict/')) return 'dict';
  if (/^veradroid\/backup\/user-backup-\d{8}-\d{6}\.tgz$/i.test(p)) return 'vdbackup';
  if (low.startsWith('veradroid/screensaver/') && /\.(png|jpe?g|bmp|gif)$/i.test(p) && p.split('/').length === 3) return 'saver';
  if ((low.startsWith('veradroid/fonts/') || low.startsWith('fonts/')) && /\.(ttf|otf|ttc)$/i.test(p)) return 'fonts';
  if (low.startsWith('documents/') && BOOK_EXT.test(p) && !/(^|\/)\./.test(p.slice(10)) && !/\.sdr\//i.test(p) && !/_crash_/.test(p)) return 'books';
  return '';
}

/** 备份时要去哪些目录找（相对 Kindle 根目录），depth = 最多再往下几层 */
const SOURCES = {
  books: [{ dir: 'documents', depth: 3 }],
  clippings: [{ file: 'documents/My Clippings.txt' }],
  progress: [{ dir: 'documents/.vdsync', depth: 2 }],
  vdbackup: [{ dir: 'veradroid/backup', depth: 0 }],
  saver: [{ dir: 'veradroid/screensaver', depth: 0 }],
  fonts: [{ dir: 'veradroid/fonts', depth: 1 }, { dir: 'fonts', depth: 1 }],
  dict: [{ dir: 'documents/dict', depth: 2 }],
};

function buildManifest(files, meta) {
  const cats = {};
  for (const f of files) { cats[f.cat] = cats[f.cat] || { count: 0, size: 0 }; cats[f.cat].count++; cats[f.cat].size += f.size || 0; }
  return Object.assign({
    kind: 'veradroid-backup', v: 1, created: new Date().toISOString(), cats,
    files: files.map((f) => ({ path: f.path, size: f.size || 0, cat: f.cat })),
  }, meta || {});
}

function parseManifest(text) {
  let j;
  try { j = JSON.parse(String(text)); } catch (_) { throw new Error('manifest.json 坏了'); }
  if (!j || j.kind !== 'veradroid-backup' || !Array.isArray(j.files)) throw new Error('这不是 VeraDroid 助手做的备份');
  return j;
}

/**
 * 恢复清单：zip 里的文件（去掉 manifest）按分类过滤，标出 Kindle 上已经有的。
 * entries = [{name, size}]；existing = Set(小写路径)；cats = 勾选的分类
 */
function planRestore(entries, existing, cats) {
  const want = new Set(cats || CAT_IDS);
  const out = [];
  for (const e of entries) {
    if (e.name === 'manifest.json' || e.name.endsWith('/')) continue;
    const cat = categoryOf(e.name);
    if (!cat || !want.has(cat)) continue;
    out.push({ path: e.name, size: e.size, cat, exists: !!(existing && existing.has(e.name.toLowerCase())) });
  }
  return out;
}

function summarize(files) {
  const s = {};
  for (const f of files) { s[f.cat] = s[f.cat] || { count: 0, size: 0 }; s[f.cat].count++; s[f.cat].size += f.size || 0; }
  return s;
}

// ------------------------------------------------------------------ zip 写（只存不压：书本身已经压缩过，省时间）
const ZIP_LIMIT = 0xffffffff - (64 << 20);   // 不做 ZIP64：总大小限制在 4 GB 以内

function dosTime(d) {
  d = d || new Date();
  return {
    time: (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1),
    date: ((Math.max(1980, d.getFullYear()) - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate(),
  };
}

async function crcOfFile(p) {
  let c = 0;
  const useNative = typeof zlib.crc32 === 'function';
  if (!useNative) return crc32(await fs.promises.readFile(p));
  for await (const chunk of fs.createReadStream(p, { highWaterMark: 1 << 20 })) c = zlib.crc32(chunk, c);
  return c >>> 0;
}

class ZipWriter {
  constructor(file) { this.file = file; this.fd = null; this.off = 0; this.central = []; }
  async open() { this.fd = await fs.promises.open(this.file, 'w'); return this; }
  async write(buf) { await this.fd.write(buf, 0, buf.length, this.off); this.off += buf.length; }
  header(name, crc, size, mtime) {
    const nb = Buffer.from(name, 'utf8');
    const t = dosTime(mtime);
    const h = Buffer.alloc(30);
    h.writeUInt32LE(0x04034b50, 0); h.writeUInt16LE(20, 4); h.writeUInt16LE(0x0800, 6); h.writeUInt16LE(0, 8);
    h.writeUInt16LE(t.time, 10); h.writeUInt16LE(t.date, 12); h.writeUInt32LE(crc, 14);
    h.writeUInt32LE(size, 18); h.writeUInt32LE(size, 22); h.writeUInt16LE(nb.length, 26); h.writeUInt16LE(0, 28);
    this.central.push({ nb, crc, size, t, off: this.off });
    return Buffer.concat([h, nb]);
  }
  check(size) { if (this.off + size > ZIP_LIMIT) throw new Error('备份超过 4 GB 了，请少选一些（比如不选“书”，书单独拷）'); }
  async addBuffer(name, buf, mtime) {
    this.check(buf.length);
    await this.write(this.header(name, crc32(buf), buf.length, mtime));
    await this.write(buf);
  }
  async addFile(name, local, mtime) {
    const size = (await fs.promises.stat(local)).size;
    this.check(size);
    await this.write(this.header(name, await crcOfFile(local), size, mtime));
    for await (const chunk of fs.createReadStream(local, { highWaterMark: 1 << 20 })) await this.write(chunk);
  }
  async close() {
    const start = this.off;
    for (const c of this.central) {
      const h = Buffer.alloc(46);
      h.writeUInt32LE(0x02014b50, 0); h.writeUInt16LE(20, 4); h.writeUInt16LE(20, 6); h.writeUInt16LE(0x0800, 8); h.writeUInt16LE(0, 10);
      h.writeUInt16LE(c.t.time, 12); h.writeUInt16LE(c.t.date, 14); h.writeUInt32LE(c.crc, 16);
      h.writeUInt32LE(c.size, 20); h.writeUInt32LE(c.size, 24); h.writeUInt16LE(c.nb.length, 28);
      h.writeUInt32LE(c.off, 42);
      await this.write(Buffer.concat([h, c.nb]));
    }
    const e = Buffer.alloc(22);
    e.writeUInt32LE(0x06054b50, 0); e.writeUInt16LE(this.central.length, 8); e.writeUInt16LE(this.central.length, 10);
    e.writeUInt32LE(this.off - start, 12); e.writeUInt32LE(start, 16);
    await this.write(e);
    await this.fd.close(); this.fd = null;
  }
  async abort() { try { if (this.fd) await this.fd.close(); } catch (_) { } this.fd = null; try { fs.unlinkSync(this.file); } catch (_) { } }
}

// ------------------------------------------------------------------ zip 读（只读目录，按需解出单个文件；支持存储和 deflate）
class ZipReader {
  constructor(file) { this.file = file; this.fd = null; this.entries = []; }
  async open() {
    this.fd = await fs.promises.open(this.file, 'r');
    try { await this.readDir(); } catch (e) { await this.close(); throw e; }
    return this;
  }
  async readDir() {
    const size = (await this.fd.stat()).size;
    const tailLen = Math.min(size, 65557);
    const tail = Buffer.alloc(tailLen);
    await this.fd.read(tail, 0, tailLen, size - tailLen);
    let eo = -1;
    for (let i = tailLen - 22; i >= 0; i--) if (tail.readUInt32LE(i) === 0x06054b50) { eo = i; break; }
    if (eo < 0) throw new Error('这不是 zip 文件，或者文件不完整');
    const count = tail.readUInt16LE(eo + 10), cdSize = tail.readUInt32LE(eo + 12), cdOff = tail.readUInt32LE(eo + 16);
    if (cdOff === 0xffffffff || count === 0xffff) throw new Error('不支持超过 4 GB 的 zip');
    const cd = Buffer.alloc(cdSize);
    await this.fd.read(cd, 0, cdSize, cdOff);
    let p = 0;
    for (let i = 0; i < count && p + 46 <= cd.length; i++) {
      if (cd.readUInt32LE(p) !== 0x02014b50) throw new Error('zip 目录坏了');
      const method = cd.readUInt16LE(p + 10), crc = cd.readUInt32LE(p + 16), csize = cd.readUInt32LE(p + 20), usize = cd.readUInt32LE(p + 24);
      const nl = cd.readUInt16LE(p + 28), el = cd.readUInt16LE(p + 30), cl = cd.readUInt16LE(p + 32), off = cd.readUInt32LE(p + 42);
      const name = cd.toString('utf8', p + 46, p + 46 + nl).replace(/\\/g, '/');
      this.entries.push({ name, method, crc, csize, size: usize, off });
      p += 46 + nl + el + cl;
    }
  }
  find(name) { return this.entries.find((e) => e.name === name); }
  async dataStart(e) {
    const h = Buffer.alloc(30);
    await this.fd.read(h, 0, 30, e.off);
    if (h.readUInt32LE(0) !== 0x04034b50) throw new Error('zip 里的文件头坏了：' + e.name);
    return e.off + 30 + h.readUInt16LE(26) + h.readUInt16LE(28);
  }
  async read(e) {
    if (typeof e === 'string') e = this.find(e);
    if (!e) return null;
    const buf = Buffer.alloc(e.csize);
    await this.fd.read(buf, 0, e.csize, await this.dataStart(e));
    const out = e.method === 0 ? buf : e.method === 8 ? zlib.inflateRawSync(buf) : null;
    if (!out) throw new Error('不支持的压缩方式：' + e.name);
    if (crc32(out) !== e.crc) throw new Error('文件校验不对（备份可能坏了）：' + e.name);
    return out;
  }
  async extractTo(e, local) {
    if (e.method !== 0 && e.method !== 8) throw new Error('不支持的压缩方式：' + e.name);
    const start = await this.dataStart(e);
    await new Promise((resolve, reject) => {
      const rs = fs.createReadStream(null, { fd: this.fd.fd, start, end: start + e.csize - 1, autoClose: false, highWaterMark: 1 << 20 });
      const ws = fs.createWriteStream(local);
      let c = 0;
      const tap = (s) => { s.on('data', (d) => { c = typeof zlib.crc32 === 'function' ? zlib.crc32(d, c) : c; }); return s; };
      const src = e.csize === 0 ? null : rs;
      if (!src) { rs.destroy(); ws.end(); ws.on('finish', resolve); return; }
      const out = e.method === 8 ? tap(src.pipe(zlib.createInflateRaw())) : tap(src);
      out.on('error', reject); ws.on('error', reject); rs.on('error', reject);
      ws.on('finish', () => {
        if (typeof zlib.crc32 === 'function' && (c >>> 0) !== e.crc) reject(new Error('文件校验不对（备份可能坏了）：' + e.name));
        else resolve();
      });
      out.pipe(ws);
    });
  }
  async close() { if (this.fd) { await this.fd.close(); this.fd = null; } }
}

module.exports = { CATS, CAT_IDS, SOURCES, BOOK_EXT, categoryOf, buildManifest, parseManifest, planRestore, summarize, ZipWriter, ZipReader, ZIP_LIMIT };
