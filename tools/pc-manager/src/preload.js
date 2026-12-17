'use strict';
const { contextBridge, ipcRenderer, webUtils } = require('electron');

const CH = ['app:info', 'device:get', 'device:refresh', 'device:pickModel', 'device:eject', 'models:list', 'install:plan', 'install:run', 'uninstall:prepare', 'kual:install',
  'books:list', 'books:pick', 'books:add', 'books:delete', 'progress:read', 'progress:export', 'progress:restore',
  'logs:collect', 'wifi:scan', 'wifi:login', 'wifi:overview', 'wifi:screenshot', 'wifi:diag', 'wifi:restart', 'wifi:open',
  'open:url', 'open:path', 'app:update',
  'jb:scan', 'jb:recommend', 'jb:cancel', 'jb:prepare', 'jb:check', 'jb:removeBins', 'jb:finish', 'jb:removeFillers', 'jb:cleanup',
  'health:scan', 'health:fixLaunch', 'backup:cats', 'backup:list', 'backup:create', 'backup:cancel', 'backup:open', 'backup:restore',
  'saver:res', 'saver:list', 'saver:pick', 'saver:preview', 'saver:make', 'saver:delete',
  'font:list', 'font:pick', 'font:add', 'font:delete', 'dict:list', 'dict:pick', 'dict:install', 'dict:delete',
  'app:list', 'app:pick', 'app:add', 'app:cancel', 'app:wifiState', 'app:wifiInstall',
  'lib:list', 'lib:dups', 'lib:delete', 'txt:check', 'txt:fix', 'txt:pickLocal', 'txt:uploadFixed', 'notes:peek', 'notes:export'];
const EV = ['device', 'install:step', 'books:progress', 'logs:step', 'wifi:found', 'wifi:scanProgress', 'wifi:diagStep', 'jb:step',
  'health:step', 'backup:step', 'saver:step', 'app:step', 'lib:step'];

contextBridge.exposeInMainWorld('vd', {
  call: (ch, ...args) => { if (!CH.includes(ch)) throw new Error('bad channel'); return ipcRenderer.invoke(ch, ...args); },
  on: (ev, fn) => { if (EV.includes(ev)) ipcRenderer.on(ev, (_e, d) => fn(d)); },
  // 界面语言（docs/i18n.md）：开窗时同步拿一次，界面脚本 i18n.js 用它翻译；改了语言重新载入页面
  i18n: (() => { try { return ipcRenderer.sendSync('i18n:get'); } catch (_) { return { lang: 'zh', pref: 'auto', table: {} }; } })(),
  setLang: (l) => ipcRenderer.invoke('i18n:set', l),
  filePath: (f) => { try { return webUtils.getPathForFile(f); } catch (_) { return f && f.path; } },
});
