// 对着真的 VeraHome 手机管理网页（或端口转发过来的模拟器）测无线接口。
// 用法：node scripts/wifi-live-test.js <ip[:端口]> <PIN> [截图保存路径] [--restart]
const wifi = require('../src/core/wifi');
const fs = require('fs');
(async () => {
  const [ip, pin, shot] = process.argv.slice(2);
  console.log('probe:', JSON.stringify(await wifi.probe(ip, 5000)));
  const s = new wifi.Session(ip);
  try { await s.login('0000' === pin ? '1111' : '0000'); console.log('wrong pin: accepted?!'); } catch (e) { console.log('wrong pin ->', e.message); }
  const st = await s.login(pin);
  console.log('state:', JSON.stringify(Object.assign({}, st, { token: st.token ? '<有>' : '<无>' })));
  const ov = await s.overview().catch((e) => 'ERR ' + e.message);
  console.log('overview keys:', ov && typeof ov === 'object' ? Object.keys(ov).join(',') : ov);
  const png = await s.screenshot();
  console.log('screenshot bytes:', png.length, png.slice(1, 4).toString());
  if (shot) fs.writeFileSync(shot, png);
  if (process.argv.includes('--restart')) console.log('restart:', JSON.stringify(await s.restart()));
})().catch((e) => { console.log('FAIL', e.message); process.exit(1); });
