'use strict';
// Wi-Fi 管理：找局域网里开着“传书”服务的 Kindle（VeraHome 的 Transfer.java，端口 8080），用 PIN 登录后调用接口。
// 登录：POST /login，正文 "pin=1234" → Set-Cookie: vdt=<会话>；之后 GET /api/state 拿 CSRF token，
// 改动类请求（POST）要带 X-VD-Token。没登录时 /api/state 回 401 {"login":true}，用来认出 VeraDroid。
const http = require('http');
const os = require('os');

const PORT = 8080;

function request(ip, method, path, opt) {
  opt = opt || {};
  // ip 可以写成 "地址:端口"（调试 / 端口转发时用），默认 8080
  const m = String(ip).match(/^(.*):(\d+)$/);
  if (m) { ip = m[1]; opt = Object.assign({}, opt, { port: +m[2] }); }
  return new Promise((resolve) => {
    const headers = Object.assign({}, opt.headers || {});
    let body = opt.body;
    if (body != null && typeof body !== 'string' && !Buffer.isBuffer(body)) { body = JSON.stringify(body); headers['Content-Type'] = 'application/json'; }
    if (body != null) headers['Content-Length'] = Buffer.byteLength(body);
    const req = http.request({ host: ip, port: opt.port || PORT, method, path, headers, timeout: opt.timeout || 8000 }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const buf = Buffer.concat(chunks);
        let json = null;
        if (/json/.test(res.headers['content-type'] || '')) { try { json = JSON.parse(buf.toString('utf8')); } catch (_) { } }
        resolve({ status: res.statusCode, headers: res.headers, buf, json });
      });
      res.on('error', () => resolve({ status: 0 }));
    });
    req.on('timeout', () => req.destroy());
    req.on('error', (e) => resolve({ status: 0, error: e.message }));
    if (body != null) req.write(body);
    req.end();
  });
}

/** 这个地址上是不是 VeraDroid 的传书服务 */
async function probe(ip, timeout) {
  const r = await request(ip, 'GET', '/api/state', { timeout: timeout || 900 });
  if (r.status === 401 && r.json && r.json.login) return { ip, needLogin: true };
  if (r.status === 200 && r.json && r.json.ok && 'books' in r.json) return { ip, needLogin: false, name: r.json.name };
  return null;
}

function localSubnets() {
  const out = [];
  for (const list of Object.values(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family !== 'IPv4' && a.family !== 4) continue;
      if (a.internal || /^169\.254\./.test(a.address)) continue;
      // 只扫 /24（家用网络够用；更大的网段扫起来太慢）
      const p = a.address.split('.');
      out.push({ base: p.slice(0, 3).join('.'), self: a.address });
    }
  }
  const seen = new Set();
  return out.filter((s) => !seen.has(s.base) && seen.add(s.base));
}

/** 扫局域网。onFound 每找到一台调用一次 */
async function scan(onFound, onProgress) {
  const nets = localSubnets();
  const ips = [];
  for (const n of nets) for (let i = 1; i < 255; i++) { const ip = n.base + '.' + i; if (ip !== n.self) ips.push(ip); }
  const found = [];
  let idx = 0, done = 0;
  const worker = async () => {
    while (idx < ips.length) {
      const ip = ips[idx++];
      const r = await probe(ip, 1200);
      done++;
      if (onProgress && done % 16 === 0) onProgress(done, ips.length);
      if (r) { found.push(r); if (onFound) onFound(r); }
    }
  };
  await Promise.all(Array.from({ length: 64 }, worker));
  return { found, subnets: nets.map((n) => n.base + '.0/24') };
}

class Session {
  constructor(ip) { this.ip = ip; this.cookie = ''; this.token = ''; }
  async login(pin) {
    const r = await request(this.ip, 'POST', '/login', { body: 'pin=' + encodeURIComponent(String(pin).trim()), headers: { 'Content-Type': 'application/x-www-form-urlencoded' } });
    if (r.status === 0) throw new Error('连不上 ' + this.ip + '：请确认 Kindle 和电脑在同一个 Wi-Fi，并且 Kindle 上“手机管理网页”开着');
    if (r.status === 429) throw new Error((r.json && r.json.msg) || '输错次数太多，请稍后再试');
    if (r.status !== 200) throw new Error((r.json && r.json.msg) || 'PIN 不对');
    const sc = [].concat(r.headers['set-cookie'] || []).join(';');
    const m = sc.match(/vdt=([^;]+)/);
    if (!m) throw new Error('登录失败（没拿到会话）');
    this.cookie = 'vdt=' + m[1];
    return this.state();
  }
  async state() {
    const r = await this.get('/api/state');
    if (r.json && r.json.token) this.token = r.json.token;
    return r.json;
  }
  async get(path, opt) {
    const r = await request(this.ip, 'GET', path, Object.assign({}, opt, { headers: { Cookie: this.cookie } }));
    this.check(r);
    return r;
  }
  async post(path, obj, opt) {
    if (!this.token) await this.state();
    let r = await request(this.ip, 'POST', path, Object.assign({}, opt, { body: obj || {}, headers: { Cookie: this.cookie, 'X-VD-Token': this.token } }));
    if (r.status === 403 && r.json && r.json.csrf) { await this.state(); r = await request(this.ip, 'POST', path, Object.assign({}, opt, { body: obj || {}, headers: { Cookie: this.cookie, 'X-VD-Token': this.token } })); }
    this.check(r);
    return r;
  }
  check(r) {
    if (r.status === 0) throw new Error('连不上 Kindle（可能已休眠、断网，或者 Kindle 上的“手机管理网页”自动关了）');
    if (r.status === 401) { const e = new Error('登录过期了，请重新输入 PIN'); e.login = true; throw e; }
    if (r.status === 423) throw new Error('Kindle 上的 VeraDroid 锁屏了，请先在 Kindle 上解锁');
  }
  async overview() { return (await this.get('/api/overview', { timeout: 15000 })).json; }
  async screenshot() {
    const r = await this.get('/api/screenshot?t=' + Date.now(), { timeout: 30000 });
    if (r.status !== 200) throw new Error('截屏失败');
    return r.buf;
  }
  async diagUpload(onStep) {
    const r = await this.post('/api/diag/upload', {});
    const since = (r.json && r.json.since) || Date.now();
    for (let i = 0; i < 90; i++) {
      await new Promise((res) => setTimeout(res, 2000));
      if (onStep) onStep(i);
      const s = (await this.get('/api/diag/result')).json || {};
      if (s.time >= since - 2000 && s.r_ok != null) {
        if (s.r_ok === '1') return { ok: true, id: s.r_id };
        return { ok: false, msg: s.r_error || '上传失败' };
      }
    }
    return { ok: false, msg: '等了 3 分钟还没结果，稍后在 Kindle 管理网页里再看看' };
  }
  async restart() { const r = await this.post('/api/sys/restart', {}); return r.json; }
  /**
   * 无线直接装 APK：和管理网页的“上传”一样，POST /api/upload?to=books（multipart，流式发送），
   * VeraHome 收到 .apk 会自动安装；返回 { ok, name, task, state, msg }，之后可以查 /api/tasks。
   */
  async uploadApk(local, onProgress) {
    const fs = require('fs');
    const pathMod = require('path');
    if (!this.token) await this.state();
    const name = pathMod.basename(local).replace(/["\r\n]/g, '_');
    const size = fs.statSync(local).size;
    const boundary = '----vdpc' + Date.now().toString(16) + Math.random().toString(16).slice(2);
    const head = Buffer.from('--' + boundary + '\r\nContent-Disposition: form-data; name="file"; filename="' + name + '"\r\nContent-Type: application/vnd.android.package-archive\r\n\r\n', 'utf8');
    const tail = Buffer.from('\r\n--' + boundary + '--\r\n', 'utf8');
    const m = String(this.ip).match(/^(.*):(\d+)$/);
    const host = m ? m[1] : this.ip, port = m ? +m[2] : PORT;
    const r = await new Promise((resolve) => {
      const req = http.request({ host, port, method: 'POST', path: '/api/upload?to=books', timeout: 120000,
        headers: { Cookie: this.cookie, 'X-VD-Token': this.token, 'Content-Type': 'multipart/form-data; boundary=' + boundary, 'Content-Length': head.length + size + tail.length } }, (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => { let json = null; try { json = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { } resolve({ status: res.statusCode, json }); });
        res.on('error', () => resolve({ status: 0 }));
      });
      req.on('timeout', () => req.destroy());
      req.on('error', () => resolve({ status: 0 }));
      req.write(head);
      let sent = 0;
      const rs = fs.createReadStream(local, { highWaterMark: 1 << 20 });
      rs.on('data', (c) => { sent += c.length; if (onProgress) onProgress(sent, size); if (!req.write(c)) { rs.pause(); req.once('drain', () => rs.resume()); } });
      rs.on('end', () => { req.end(tail); });
      rs.on('error', () => req.destroy());
    });
    this.check(r);
    if (!r.json) throw new Error('上传失败（HTTP ' + r.status + '）');
    if (!r.json.ok) throw new Error(r.json.msg || '上传失败');
    const it = (r.json.results || [])[0] || {};
    if (it.ok === false) throw new Error(it.msg || it.error || '安装失败');
    return it;
  }
  async tasks() { return ((await this.get('/api/tasks')).json || {}).tasks || []; }
  webUrl() { return 'http://' + (/:\d+$/.test(this.ip) ? this.ip : this.ip + ':' + PORT) + '/'; }
  /** 会话 cookie 的值（给内嵌网页用，不把 PIN 放进网址） */
  sessionValue() { return this.cookie.replace(/^vdt=/, ''); }
}

module.exports = { request, probe, scan, Session, localSubnets, PORT };
