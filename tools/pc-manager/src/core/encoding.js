'use strict';
// TXT 乱码修复：认出 GBK / GB18030 / Big5 / UTF-16 / UTF-8，转成 UTF-8。纯逻辑，不碰设备。
// 办法：先看 BOM；再看是不是合法 UTF-8；再看 0 字节的分布猜无 BOM 的 UTF-16；
// 最后 GB18030 和 Big5 各解一遍，按“常用汉字占比 − 乱码占比”打分，分高的赢。
const iconv = require('iconv-lite');

// 常用汉字（简体 + 繁体常见字），用来给两种解码结果打分
const COMMON = new Set(Array.from(
  '的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里用道行所然家种事成方多经么去法学如都同现当没动面起看定天分还进好小部其些主样理心她本前开但因只从想实日军者意无力它与长把机十民第公此已工使情明性知全三又关点正业外将两高间由问很最重并物手应战向头文体政美相见被利什二等产或新己制身果加西斯月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比员解水名真论处走义各入几口认条平系气题活尔更别打女变四神总何电数安少报才结反受目太量再感建务做接必场件计管期市直德资命山金指克许统区保至队形社便空决治展马科司五基眼书非则听白却界达光放强即像难且权思王象完设式色路记南品住告类求据程北边死张该交规万取拉格望觉术领共确传师观清今切院让识候带导争运笑飞风步改收根干造言联持组每济车亲极林服快办议往元英士证近失转夫令准布始怎呢存未远叫台单影具罗字爱击流备兵连调深商算质团集百需价花党华城石级整府离况亚请技际约示复病息究线似官火断精满支视消越器容照须九增研写称企八功吗包片史委乎查轻易早曾除农找装广显吧阿李标谈吃图念六引历首医局突专费号尽另周较注语仅考落青随选列武红响虽推势参希古众构房半节土投某案黑维革划敌致陈律足态护七兴派孩验责营星够章音跟志底站严巴例防族供效续施留讲型料终答紧黄绝奇察母京段依批群项故按河米围江织害斗双境客纪采举杀攻父苏密低朝友诉止细愿千值仍男钱破网热助倒育属坐帝限船脸职速刻乐否刚威毛状率甚独球般普怕弹校苦创假久错承印晚兰试股拿脑预谁益阳若哪微尼继送急血惊伤素药适波夜省初喜卫源食险待述陆习置居劳财环排福纳欢雷警获模充负云停木游龙树疑层冷洲冲射略范竟句室异激汉村哈策演简卡罪判担州静退既衣您宗积余痛检差富灵协角占配征修皮挥胜降阶审沉坚善妈刘读啊超免压银买皇养伊怀执副乱抗犯追帮宣佛岁航优怪香著田铁控税左右份穿艺背阵草脚概恶块顿敢守酒岛托央户烈洋哥索胡款靠评版宝座释景顾弟登货互付伯慢欧换闻危忙核暗姐介坏讨丽良序升监临亮露永呼味野架域沙掉括舰鱼杂误湖钟奔' +
  '這個們來為國說時會對發過後裡種經麼學現當沒動還進樣開從實軍無與長機民業將兩間問題頭體們見產處義條變報結書則聽們卻達難權觀還讓識帶導爭運飛風車親極議證轉傳師準佈單爭寫稱農裝廣顯圖歷醫專費號盡較語僅隨選紅響雖勢參眾構節維劃敵陳態護興驗責營夠續講終緊黃絕紀採舉殺蘇細願錢網熱屬職陽繼聽驚傷藥適衛險陸習勞財環歡雷獲層龍樹衝範異漢簡擔靜檢協勝階審堅媽劉讀買養懷執亂幫宣歲優鐵稅藝陣臉麗監臨亮聞闊們說話這裏時間愛點'));
const PUNCT = /[\s　-〿＀-￯，。！？、；：“”‘’（）《》…—\x20-\x7e]/;

function hasBom(buf) {
  if (buf.length >= 3 && buf[0] === 0xef && buf[1] === 0xbb && buf[2] === 0xbf) return 'utf8';
  if (buf.length >= 2 && buf[0] === 0xff && buf[1] === 0xfe) return 'utf16le';
  if (buf.length >= 2 && buf[0] === 0xfe && buf[1] === 0xff) return 'utf16be';
  return '';
}

function isUtf8(buf) {
  // 只看前 256 KB；截断处可能切在一个字中间，退 1–3 个字节再试
  const s = buf.length > 262144 ? buf.subarray(0, 262144) : buf;
  const dec = new TextDecoder('utf-8', { fatal: true });
  for (let cut = 0; cut <= (s === buf ? 0 : 3); cut++) {
    try { dec.decode(s.subarray(0, s.length - cut)); return true; } catch (_) { }
  }
  return false;
}

function isAscii(buf) {
  const n = Math.min(buf.length, 262144);
  for (let i = 0; i < n; i++) if (buf[i] >= 0x80) return false;
  return true;
}

/** 没有 BOM 的 UTF-16：中文 / 英文混排时，大量 0 字节集中在奇数位（LE）或偶数位（BE） */
function guessUtf16(buf) {
  const n = Math.min(buf.length, 65536) & ~1;
  if (n < 8) return '';
  let evenZero = 0, oddZero = 0;
  for (let i = 0; i < n; i += 2) { if (buf[i] === 0) evenZero++; if (buf[i + 1] === 0) oddZero++; }
  const half = n / 2;
  if (oddZero > half * 0.2 && evenZero < half * 0.05) return 'utf16le';
  if (evenZero > half * 0.2 && oddZero < half * 0.05) return 'utf16be';
  return '';
}

/** 一段解出来的文字像不像正常中文：常用字占比 − 乱码（U+FFFD、私用区、生僻控制字符）占比×5 */
function scoreText(s) {
  let hit = 0, bad = 0, total = 0;
  for (const ch of s) {
    const c = ch.codePointAt(0);
    if (c < 0x80 && PUNCT.test(ch)) continue;
    total++;
    if (c === 0xfffd || (c >= 0xe000 && c <= 0xf8ff) || (c < 0x20 && c !== 9 && c !== 10 && c !== 13)) bad++;
    else if (COMMON.has(ch)) hit++;
  }
  if (!total) return 0;
  return (hit - bad * 5) / total;
}

/**
 * 认编码。返回 { enc, confidence, label }，enc ∈ utf8 / utf8bom / ascii / utf16le / utf16be / gb18030 / big5
 */
function detect(buf) {
  if (!buf || !buf.length) return { enc: 'ascii', confidence: 1, label: '空文件' };
  const bom = hasBom(buf);
  if (bom === 'utf8') return { enc: 'utf8bom', confidence: 1, label: 'UTF-8（带 BOM）' };
  if (bom) return { enc: bom, confidence: 1, label: bom === 'utf16le' ? 'UTF-16 LE' : 'UTF-16 BE' };
  const u16 = guessUtf16(buf);
  if (u16) return { enc: u16, confidence: 0.8, label: u16 === 'utf16le' ? 'UTF-16 LE（无 BOM）' : 'UTF-16 BE（无 BOM）' };
  if (isAscii(buf)) return { enc: 'ascii', confidence: 1, label: '纯英文（ASCII）' };
  if (isUtf8(buf)) return { enc: 'utf8', confidence: 0.95, label: 'UTF-8' };
  const sample = buf.subarray(0, Math.min(buf.length, 65536));
  const gb = scoreText(iconv.decode(sample, 'gb18030'));
  const b5 = scoreText(iconv.decode(sample, 'big5'));
  // 没有 BOM、又几乎全是汉字的 UTF-16（没有 0 字节可看）：也解一遍比分数，要明显更好才算
  if (sample.length % 2 === 0 || buf.length > sample.length) {
    const even = sample.subarray(0, sample.length & ~1);
    const le = scoreText(iconv.decode(even, 'utf16le')), be = scoreText(iconv.decode(even, 'utf16be'));
    const best = Math.max(gb, b5) + 0.15;
    if (le > best && le >= be) return { enc: 'utf16le', confidence: 0.7, label: 'UTF-16 LE（无 BOM）' };
    if (be > best) return { enc: 'utf16be', confidence: 0.7, label: 'UTF-16 BE（无 BOM）' };
  }
  if (b5 > gb) return { enc: 'big5', confidence: Math.max(0.3, Math.min(0.95, b5 - gb + 0.5)), label: 'Big5（繁体）' };
  return { enc: 'gb18030', confidence: Math.max(0.3, Math.min(0.95, gb - b5 + 0.5)), label: 'GBK / GB18030（简体）' };
}

/** 解成字符串（去掉 BOM） */
function decode(buf, enc) {
  switch (enc) {
    case 'utf8': case 'ascii': return buf.toString('utf8');
    case 'utf8bom': return buf.subarray(3).toString('utf8');
    case 'utf16le': return iconv.decode(hasBom(buf) === 'utf16le' ? buf.subarray(2) : buf, 'utf16le');
    case 'utf16be': return iconv.decode(hasBom(buf) === 'utf16be' ? buf.subarray(2) : buf, 'utf16be');
    case 'gb18030': case 'gbk': return iconv.decode(buf, 'gb18030');
    case 'big5': return iconv.decode(buf, 'big5');
    default: throw new Error('不认识的编码：' + enc);
  }
}

/** 已经是 UTF-8（或纯英文）就不用转 */
function needsFix(enc) { return !(enc === 'utf8' || enc === 'ascii'); }

/** 转成 UTF-8（不带 BOM；Kindle 和 VeraDroid 阅读器都认），返回 { buf, enc, label, changed } */
function toUtf8(buf, forceEnc) {
  const d = forceEnc ? { enc: forceEnc, label: forceEnc } : detect(buf);
  if (!needsFix(d.enc)) return { buf, enc: d.enc, label: d.label, changed: false };
  const text = decode(buf, d.enc);
  return { buf: Buffer.from(text, 'utf8'), enc: d.enc, label: d.label, changed: true, preview: text.slice(0, 300) };
}

module.exports = { detect, decode, toUtf8, needsFix, scoreText, guessUtf16, isUtf8 };
