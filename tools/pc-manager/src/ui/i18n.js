// 电脑助手界面的翻译（docs/i18n.md）：词条表由 preload 从主进程同步拿到（src/i18n/<lang>.txt），中文界面什么都不做。
// 页面上的中文文字（静态的、脚本后来插进去的、title / placeholder 等属性）按原文查表换掉；带 {0} 的词条当句式用，变量部分再查一次表。
// 侧栏底部的语言下拉框（id langSel）也在这里接上：改了就存设置、重新载入。运行时和 VeraHome 传书网页的 web-i18n.js 是同一套。
(function () {
  var I = (window.vd && window.vd.i18n) || { lang: 'zh', pref: 'auto', table: {} };
  document.addEventListener('DOMContentLoaded', function () {
    var sel = document.getElementById('langSel');
    if (!sel) return;
    sel.value = I.pref || 'auto';
    sel.addEventListener('change', function () {
      window.vd.setLang(sel.value).then(function (ok) { if (ok) location.reload(); });
    });
  });
  document.documentElement.lang = I.lang === 'ja' ? 'ja' : I.lang === 'en' ? 'en' : 'zh-CN';
  var D = I.lang === 'zh' ? null : I.table;
  if (!D || !Object.keys(D).length) { window.T = function (s) { return s; }; return; }
  var X = {}, P = [], CJK = /[一-鿿\u3000-\u303f\uff00-\uffef]/;   // 中文标点也算：单独的“）。”“，”文本节点也要换
  var keys = Object.keys(D).sort(function (a, b) { return b.length - a.length; });
  keys.forEach(function (k) {
    if (!/\{\d\}/.test(k)) { X[k] = D[k]; return; }
    var ids = [];
    var re = '^' + k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/\\\{(\d)\\\}/g, function (m, i) { ids.push(+i); return '([\\s\\S]+?)'; }) + '$';
    P.push([new RegExp(re), ids, D[k]]);
  });
  function tr(s) {
    if (!s || !CJK.test(s)) return s;
    if (Object.prototype.hasOwnProperty.call(X, s)) return X[s];
    var m = /^(\s*)([\s\S]*?)(\s*)$/.exec(s), b = m[2];
    if (b !== s && Object.prototype.hasOwnProperty.call(X, b)) return m[1] + X[b] + m[3];
    for (var i = 0; i < P.length; i++) {
      var r = P[i][0].exec(b);
      if (!r) continue;
      var out = P[i][2], ids = P[i][1];
      for (var j = 0; j < ids.length; j++) out = out.split('{' + ids[j] + '}').join(tr(r[j + 1]));
      return m[1] + out + m[3];
    }
    return s;
  }
  window.T = tr;
  var ATTR = ['title', 'placeholder', 'aria-label', 'data-title', 'alt'];
  function attrs(el) {
    for (var i = 0; i < ATTR.length; i++) {
      var v = el.getAttribute(ATTR[i]);
      if (v && CJK.test(v)) { var t = tr(v); if (t !== v) el.setAttribute(ATTR[i], t); }
    }
  }
  function walk(n) {
    if (n.nodeType === 3) {
      var p = n.parentNode;
      if (p && (p.nodeName === 'SCRIPT' || p.nodeName === 'STYLE' || p.nodeName === 'TEXTAREA')) return;
      var v = n.nodeValue, t = tr(v);
      if (t !== v) n.nodeValue = t;
      return;
    }
    if (n.nodeType !== 1) return;
    if (n.nodeName === 'SCRIPT' || n.nodeName === 'STYLE') return;
    attrs(n);
    if (n.isContentEditable || n.nodeName === 'TEXTAREA') return;
    for (var c = n.firstChild; c; c = c.nextSibling) walk(c);
  }
  new MutationObserver(function (ms) {
    for (var i = 0; i < ms.length; i++) {
      var m = ms[i];
      if (m.type === 'childList') for (var j = 0; j < m.addedNodes.length; j++) walk(m.addedNodes[j]);
      else if (m.type === 'characterData') walk(m.target);
      else if (m.type === 'attributes') attrs(m.target);
    }
  }).observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ATTR });
  document.addEventListener('DOMContentLoaded', function () { walk(document.documentElement); });
  var c0 = window.confirm;
  window.confirm = function (s) { return c0.call(window, tr(String(s))); };
  var a0 = window.alert;
  window.alert = function (s) { return a0.call(window, tr(String(s))); };
})();
