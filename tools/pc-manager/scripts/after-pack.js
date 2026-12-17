// electron-builder afterPack：macOS 没有开发者证书时做“临时签名”（ad-hoc）。
// 不签的话 Apple 芯片的 Mac 会说“已损坏，无法打开”；临时签名后用户右键“打开”一次即可。
const { execFileSync } = require('child_process');
const path = require('path');
exports.default = async function (ctx) {
  if (ctx.electronPlatformName !== 'darwin') return;
  const app = path.join(ctx.appOutDir, ctx.packager.appInfo.productFilename + '.app');
  execFileSync('codesign', ['--force', '--deep', '--sign', '-', app], { stdio: 'inherit' });
  execFileSync('codesign', ['--verify', '--deep', '--strict', app], { stdio: 'inherit' });
  console.log('  • ad-hoc signed ' + app);
};
