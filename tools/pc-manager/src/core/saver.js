'use strict';
// 屏保制作：裁切尺寸计算、彩色 → 8 位灰度、缩放、提亮 / 对比度、灰度 PNG 编码。纯 JS，不依赖原生模块。
// 图片解码在主进程用 Electron 的 nativeImage（toBitmap 给 BGRA），这里只处理像素缓冲，方便单元测试。
const zlib = require('zlib');

// 屏幕分辨率（竖放，宽 x 高）。没把握的机型不写，界面上让用户选常见值。
const RES = {
  pw2: [758, 1024], kt2: [600, 800], kt3: [600, 800], kt4: [600, 800],
  kv: [1072, 1448], pw3: [1072, 1448], pw4: [1072, 1448], oa1: [1072, 1448], kt5: [1072, 1448], kt6: [1072, 1448],
  pw5: [1236, 1648],
  oa2: [1264, 1680], oa3: [1264, 1680], pw6: [1264, 1680], cs: [1264, 1680],
  ks: [1860, 2480], ks2: [1860, 2480],
};
const COMMON = [[1072, 1448], [1236, 1648], [1264, 1680], [1860, 2480], [758, 1024], [600, 800]];

/** 机型 id → { w, h, sure }；不认识的给 1264x1680 并标 sure=false，让用户确认 */
function resolutionFor(modelId) {
  const r = RES[modelId];
  if (r) return { w: r[0], h: r[1], sure: true };
  return { w: 1264, h: 1680, sure: false };
}

/**
 * 算缩放和摆放位置。mode = 'cover'（居中铺满，多出来的裁掉）| 'contain'（完整显示，四周补白）
 * 返回 { scale, rw, rh, ox, oy }：先把原图缩放到 rw x rh，再放到目标画布的 (ox, oy)（cover 时是负数 = 裁掉的部分）
 */
function cropPlan(sw, sh, dw, dh, mode) {
  if (!(sw > 0 && sh > 0 && dw > 0 && dh > 0)) throw new Error('图片尺寸不对');
  const scale = mode === 'contain' ? Math.min(dw / sw, dh / sh) : Math.max(dw / sw, dh / sh);
  let rw = Math.max(1, Math.round(sw * scale)), rh = Math.max(1, Math.round(sh * scale));
  // 四舍五入后差 1 像素时贴边
  if (mode !== 'contain') { if (Math.abs(rw - dw) <= 1) rw = Math.max(rw, dw); if (Math.abs(rh - dh) <= 1) rh = Math.max(rh, dh); }
  else { if (Math.abs(rw - dw) <= 1) rw = Math.min(rw, dw); if (Math.abs(rh - dh) <= 1) rh = Math.min(rh, dh); }
  return { scale, rw, rh, ox: Math.round((dw - rw) / 2), oy: Math.round((dh - rh) / 2) };
}

/** BGRA（nativeImage.toBitmap 的格式）→ 灰度；透明部分当白底。order='rgba' 时按 RGBA 读 */
function toGray(px, w, h, order) {
  const g = new Uint8Array(w * h);
  const rI = order === 'rgba' ? 0 : 2, bI = order === 'rgba' ? 2 : 0;
  for (let i = 0, j = 0; i < g.length; i++, j += 4) {
    const a = px[j + 3] / 255;
    const y = 0.299 * px[j + rI] + 0.587 * px[j + 1] + 0.114 * px[j + bI];
    g[i] = Math.round(y * a + 255 * (1 - a));
  }
  return g;
}

/** 顺时针转 90 / 180 / 270 度，返回 { g, w, h } */
function rotate(g, w, h, deg) {
  deg = ((deg % 360) + 360) % 360;
  if (!deg) return { g, w, h };
  if (deg === 180) { const o = new Uint8Array(g.length); for (let i = 0; i < g.length; i++) o[i] = g[g.length - 1 - i]; return { g: o, w, h }; }
  const o = new Uint8Array(g.length);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const v = g[y * w + x];
    if (deg === 90) o[x * h + (h - 1 - y)] = v; else o[(w - 1 - x) * h + y] = v;
  }
  return { g: o, w: h, h: w };
}

// 一维重采样：缩小用面积平均，放大用双线性。src 每行 / 每列 n 个，输出 m 个
function weights(n, m) {
  const list = [];
  if (m <= n) {
    const r = n / m;
    for (let i = 0; i < m; i++) {
      const a = i * r, b = a + r, ws = [];
      for (let k = Math.floor(a); k < Math.ceil(b) && k < n; k++) {
        const c = Math.min(b, k + 1) - Math.max(a, k);
        if (c > 0) ws.push([k, c / r]);
      }
      list.push(ws);
    }
  } else {
    const r = (n - 1) / Math.max(1, m - 1);
    for (let i = 0; i < m; i++) {
      const x = i * r, k = Math.min(n - 1, Math.floor(x)), f = x - k;
      list.push(f > 0 && k + 1 < n ? [[k, 1 - f], [k + 1, f]] : [[k, 1]]);
    }
  }
  return list;
}

/** 灰度图缩放到 nw x nh（先横后竖） */
function resize(g, w, h, nw, nh) {
  if (w === nw && h === nh) return g;
  const wx = weights(w, nw), wy = weights(h, nh);
  const tmp = new Float32Array(nw * h);
  for (let y = 0; y < h; y++) {
    const row = y * w, orow = y * nw;
    for (let x = 0; x < nw; x++) { let s = 0; for (const [k, c] of wx[x]) s += g[row + k] * c; tmp[orow + x] = s; }
  }
  const out = new Uint8Array(nw * nh);
  for (let y = 0; y < nh; y++) {
    const ws = wy[y], orow = y * nw;
    for (let x = 0; x < nw; x++) { let s = 0; for (const [k, c] of ws) s += tmp[k * nw + x] * c; out[orow + x] = Math.max(0, Math.min(255, Math.round(s))); }
  }
  return out;
}

/** 提亮（-1..1，0 不变）和对比度（倍数，1 不变），原地改 */
function adjust(g, brightness, contrast) {
  const b = (+brightness || 0) * 255, c = contrast == null ? 1 : +contrast;
  if (!b && c === 1) return g;
  const lut = new Uint8Array(256);
  for (let v = 0; v < 256; v++) lut[v] = Math.max(0, Math.min(255, Math.round((v - 128) * c + 128 + b)));
  for (let i = 0; i < g.length; i++) g[i] = lut[g[i]];
  return g;
}

/** 按 cropPlan 把灰度原图摆到 dw x dh 的白底画布上 */
function compose(g, sw, sh, dw, dh, mode) {
  const p = cropPlan(sw, sh, dw, dh, mode);
  const r = resize(g, sw, sh, p.rw, p.rh);
  const out = new Uint8Array(dw * dh).fill(255);
  for (let y = 0; y < dh; y++) {
    const sy = y - p.oy;
    if (sy < 0 || sy >= p.rh) continue;
    const x0 = Math.max(0, p.ox), x1 = Math.min(dw, p.ox + p.rw);
    if (x1 > x0) out.set(r.subarray(sy * p.rw + (x0 - p.ox), sy * p.rw + (x1 - p.ox)), y * dw + x0);
  }
  return out;
}

// ------------------------------------------------------------------ PNG（8 位灰度）
let CRC_T = null;
function crc32(buf) {
  if (typeof zlib.crc32 === 'function') return zlib.crc32(buf) >>> 0;
  if (!CRC_T) { CRC_T = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; CRC_T[n] = c >>> 0; } }
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = CRC_T[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, 'latin1'), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
function encodePng(g, w, h) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; ihdr[9] = 0; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  // 每行用 Up 过滤（照片压缩得更小）
  const raw = Buffer.alloc((w + 1) * h);
  for (let y = 0; y < h; y++) {
    const o = y * (w + 1);
    raw[o] = y ? 2 : 0;
    for (let x = 0; x < w; x++) raw[o + 1 + x] = y ? (g[y * w + x] - g[(y - 1) * w + x]) & 0xff : g[x];
  }
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw, { level: 9 })), chunk('IEND', Buffer.alloc(0))]);
}

/** 读 PNG 头里的宽高和颜色类型（测试 / 核对用） */
function pngInfo(buf) {
  if (!buf || buf.length < 33 || buf.readUInt32BE(0) !== 0x89504e47) return null;
  return { w: buf.readUInt32BE(16), h: buf.readUInt32BE(20), depth: buf[24], color: buf[25] };
}

/**
 * 整条流水线：BGRA 像素 → 灰度 PNG。
 * opts = { w, h（目标尺寸）, mode: cover|contain, rotate: 0|90|180|270, brightness, contrast, order }
 */
function makeSaver(px, sw, sh, opts) {
  let g = toGray(px, sw, sh, opts.order);
  if (opts.rotate) { const r = rotate(g, sw, sh, opts.rotate); g = r.g; sw = r.w; sh = r.h; }
  const out = compose(g, sw, sh, opts.w, opts.h, opts.mode === 'contain' ? 'contain' : 'cover');
  adjust(out, opts.brightness, opts.contrast);
  return encodePng(out, opts.w, opts.h);
}

/** 屏保文件名：saver-YYYYMMDD-HHMMSS-序号.png */
function saverName(i, d) {
  d = d || new Date();
  const z = (n) => String(n).padStart(2, '0');
  return 'saver-' + d.getFullYear() + z(d.getMonth() + 1) + z(d.getDate()) + '-' + z(d.getHours()) + z(d.getMinutes()) + z(d.getSeconds()) + '-' + (i + 1) + '.png';
}

module.exports = { RES, COMMON, resolutionFor, cropPlan, toGray, rotate, resize, adjust, compose, encodePng, pngInfo, makeSaver, saverName, crc32 };
