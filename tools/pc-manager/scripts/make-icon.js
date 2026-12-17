// 生成应用图标 build/icon.png（1024x1024，透明圆角）。用法：npx electron scripts/make-icon.js
const { app, BrowserWindow } = require('electron');
const fs = require('fs');
const path = require('path');
app.whenReady().then(async () => {
  const w = new BrowserWindow({ show: false });
  await w.loadURL('data:text/html,<canvas id=c width=1024 height=1024></canvas>');
  const url = await w.webContents.executeJavaScript(`(() => {
    const c = document.getElementById('c'), g = c.getContext('2d');
    const rr = (x, y, w, h, r) => { g.beginPath(); g.moveTo(x + r, y); g.arcTo(x + w, y, x + w, y + h, r); g.arcTo(x + w, y + h, x, y + h, r); g.arcTo(x, y + h, x, y, r); g.arcTo(x, y, x + w, y, r); g.closePath(); };
    g.fillStyle = '#22221f'; rr(100, 100, 824, 824, 190); g.fill();
    g.fillStyle = '#f6f5f1'; rr(277, 192, 470, 640, 44); g.fill();
    g.fillStyle = '#22221f'; g.font = 'bold 400px Georgia, serif'; g.textAlign = 'center'; g.textBaseline = 'middle'; g.fillText('V', 512, 500);
    return c.toDataURL('image/png');
  })()`);
  fs.writeFileSync(path.join(__dirname, '..', 'build', 'icon.png'), Buffer.from(url.split(',')[1], 'base64'));
  app.quit();
});
