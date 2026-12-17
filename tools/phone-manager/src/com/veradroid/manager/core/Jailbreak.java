package com.veradroid.manager.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一键越狱向导的纯逻辑（和电脑助手 tools/pc-manager/src/core/jailbreak.js 同一套规则，改一边要同步改另一边）。
 * 事实来源 kindlemodding.org（2026-12-13 核对）。本应用不带任何越狱文件，越狱用的书运行时从官方地址下载。
 * <ul>
 * <li>SpiderCat：固件 5.16.3–5.19.5；KT5/KT6、PW5、PW6、Scribe 1/2、Colorsoft；PW4 / KT4 / Oasis 3 有限支持。一本 spidercat.azw3。</li>
 * <li>Véra：每个机型支持的固件见 VERA_FW（抄自 kindlemodding.org/vera 下载页，和电脑助手同一张表）；不支持 PW4 / KT4 / Oasis 3。
 *     Font Calibration 书 + Véra 书（vera/books/&lt;机型代号&gt;-&lt;固件&gt;-jb.azw3，全小写）都由手机下载放进 documents。</li>
 * <li>Shadow 5.19.4–5.19.6、WinterBreak ≤5.18.0.2、Sanctuary 5.16.4–5.18.3、≤5.6 老方法：只给教程。</li>
 * <li>Scribe 3 / Scribe Colorsoft：没有可用越狱。</li>
 * </ul>
 */
public final class Jailbreak {
    public static final long MB = 1048576L;
    public static final String GUIDE = "https://veradroid.wenjin.jp/guide/docs/jailbreak";
    public static final String SPIDERCAT_URL = "https://kindlemodding.org/spidercat/spidercat.azw3";
    public static final String FONTCAL_URL = "https://kindlemodding.org/vera/books/fontcal.azw3";

    public static final String SPIDERCAT = "spidercat", VERA = "vera", SHADOW = "shadow", WINTERBREAK = "winterbreak", SANCTUARY = "sanctuary", LEGACY = "legacy";
    /** 自动程度 */
    public static final int AUTO_FULL = 2, AUTO_PARTIAL = 1, AUTO_GUIDE = 0;

    private Jailbreak() { }

    // ------------------------------------------------------------------ 机型（越狱分组）
    public static final class JbModel {
        /** name 给人看；key = 越狱分组（方法表用）；id = models.js 的机型 id（Véra 固件表用） */
        public final String name, key, id, hint;
        public final boolean mtp;
        JbModel(String name, String key, String id, boolean mtp, String hint) { this.name = name; this.key = key; this.id = id; this.mtp = mtp; this.hint = hint; }
    }
    private static final List<String> NEW_MTP = Arrays.asList("k11", "kpw5", "kpw6", "scribe", "cs7");
    public static final List<JbModel> MODELS;
    static {
        List<JbModel> m = new ArrayList<JbModel>();
        m.add(new JbModel("Paperwhite 6（2024）", "kpw6", "pw6", true, ""));
        m.add(new JbModel("Colorsoft（彩屏 7 寸）", "cs7", "cs", true, ""));
        m.add(new JbModel("Paperwhite 5（2021）", "kpw5", "pw5", true, ""));
        m.add(new JbModel("入门款 2022（KT5）", "k11", "kt5", true, ""));
        m.add(new JbModel("入门款 2024（KT6）", "k11", "kt6", true, ""));
        m.add(new JbModel("Scribe 第 1 代（2022）", "scribe", "ks", true, ""));
        m.add(new JbModel("Scribe 第 2 代（2024）", "scribe", "ks2", true, ""));
        m.add(new JbModel("Paperwhite 4 / 入门款 KT4 / Oasis 3", "kpw4", "pw4", false, "数据线是 U 盘模式"));
        m.add(new JbModel("Scribe 3 / Scribe Colorsoft", "nojb", "ks3", true, "目前没有可用的越狱"));
        m.add(new JbModel("Paperwhite 7 / 入门款 2026", "new", "pw7", true, "太新，目前没有确认的越狱"));
        m.add(new JbModel("更老的：PW2 / PW3 / Voyage / Oasis 1·2 等", "old", "pw3", false, "只能照教程手动越狱"));
        MODELS = Collections.unmodifiableList(m);
    }

    /** models.js 的机型 id → 越狱分组（jailbreak.js 的 JB_MODEL；不认识的算老机型）；空返回 "" */
    public static String jbKey(String modelId) {
        if (modelId == null || modelId.isEmpty()) return "";
        String[][] t = { { "pw4", "kpw4" }, { "kt4", "kpw4" }, { "oa3", "kpw4" }, { "kt5", "k11" }, { "kt6", "k11" }, { "pw5", "kpw5" }, { "pw6", "kpw6" },
            { "ks", "scribe" }, { "ks2", "scribe" }, { "cs", "cs7" }, { "ks3", "nojb" }, { "ksc", "nojb" }, { "pw7", "new" }, { "kt7", "new" } };
        for (String[] x : t) if (x[0].equals(modelId)) return x[1];
        return "old";
    }

    /** models.js 的机型 id → MODELS 里的下标 */
    public static int indexOf(String modelId) {
        if (modelId == null) return -1;
        for (int i = 0; i < MODELS.size(); i++) if (MODELS.get(i).id.equals(modelId)) return i;
        String k = jbKey(modelId);
        if (k.isEmpty()) return -1;
        for (int i = 0; i < MODELS.size(); i++) if (MODELS.get(i).key.equals(k)) return i;
        return -1;
    }

    /** 按数据线类型和 USB 设备名猜一个机型（只是建议）。 */
    public static int suggest(boolean mtp, String usbName) {
        String s = usbName == null ? "" : usbName.toLowerCase(Locale.US);
        if (!mtp) return indexOf("pw4");
        if (s.contains("colorsoft")) return s.contains("scribe") ? indexOf("ks3") : indexOf("cs");
        if (s.contains("scribe")) return indexOf("ks");
        return 0;
    }

    // ------------------------------------------------------------------ Véra 固件表
    public static final class VeraFw {
        public final String code;
        public final List<String> fws;
        VeraFw(String code, List<String> fws) { this.code = code; this.fws = fws; }
    }
    public static final String VERA_PAGE = "https://kindlemodding.org/vera/";
    public static final String VERA_BOOKS = "https://kindlemodding.org/vera/books/";
    /** 抄自 kindlemodding.org/vera 下载页（2026-12-13，和电脑助手 tools/pc-manager/src/core/jailbreak.js 的 VERA_FW 一样） */
    static final String VERA_FW_JSON = "{\"kt5\": {\"code\": \"kt5\", \"fws\": [\"5.19.2.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\", \"5.17.1.0.3\", \"5.17.1\"]}, \"kt6\": {\"code\": \"kt6\", \"fws\": [\"5.20.3\", \"5.20.2.0.1\", \"5.20.2\", \"5.20.1.0.2\", \"5.20.1\", \"5.19.6\", \"5.19.5\", \"5.19.4.0.1\", \"5.19.3.0.2\", \"5.19.3.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.1.5\", \"5.18.1\", \"5.17.1.0.4\", \"5.17.1.0.2\"]}, \"pw5\": {\"code\": \"pw5\", \"fws\": [\"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\", \"5.17.1.0.3\", \"5.17.1\"]}, \"pw6\": {\"code\": \"pw6\", \"fws\": [\"5.20.3\", \"5.20.2.0.1\", \"5.20.2\", \"5.20.1.0.2\", \"5.20.1\", \"5.19.6\", \"5.19.5\", \"5.19.4.0.1\", \"5.19.4\", \"5.19.3.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\", \"5.17.1.0.4\", \"5.17.1.0.2\"]}, \"cs\": {\"code\": \"cs\", \"fws\": [\"5.20.3\", \"5.20.2.0.1\", \"5.20.2\", \"5.20.1.0.2\", \"5.20.1\", \"5.19.6\", \"5.19.5\", \"5.19.4.0.1\", \"5.19.4\", \"5.19.3.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\"]}, \"ks\": {\"code\": \"ks\", \"fws\": [\"5.20.3\", \"5.20.2.0.1\", \"5.20.2\", \"5.20.1.0.2\", \"5.20.1\", \"5.19.6\", \"5.19.5\", \"5.19.4.0.1\", \"5.19.4\", \"5.19.3.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\", \"5.17.3\", \"5.17.2\", \"5.17.1.0.1\"]}, \"ks2\": {\"code\": \"ks2\", \"fws\": [\"5.20.3\", \"5.20.2.0.1\", \"5.20.2\", \"5.20.1.0.2\", \"5.20.1\", \"5.19.6\", \"5.19.5\", \"5.19.4.0.1\", \"5.19.3.0.1\", \"5.19.2\", \"5.18.6\", \"5.18.5.0.1\", \"5.18.5\", \"5.18.4.0.1\", \"5.18.4\", \"5.18.3\", \"5.18.2\", \"5.18.1\", \"5.17.3\"]}}";
    private static Map<String, VeraFw> veraFw = parseTable(VERA_FW_JSON);

    private static Map<String, VeraFw> parseTable(String json) {
        Map<String, VeraFw> r = new LinkedHashMap<String, VeraFw>();
        Map<String, Object> m = Json.obj(Json.parse(json));
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Map<String, Object> v = Json.obj(e.getValue());
            List<String> fws = new ArrayList<String>();
            for (Object o : Json.arr(v.get("fws"))) fws.add(String.valueOf(o));
            r.put(e.getKey(), new VeraFw(Json.str(v, "code", e.getKey()), fws));
        }
        return r;
    }

    public static Map<String, VeraFw> veraTable() { return Collections.unmodifiableMap(veraFw); }

    /** 从网页刷新到的表（parseVeraPage 的结果）；空的不换 */
    public static void setVeraTable(Map<String, VeraFw> t) { if (t != null && !t.isEmpty()) veraFw = new LinkedHashMap<String, VeraFw>(t); }

    private static final Pattern PAGE_MODEL = Pattern.compile("^(\\w+): \\{");
    private static final Pattern PAGE_FW = Pattern.compile("^'(\\d+\\.[\\d.]+)',?$");

    /** 从 kindlemodding.org/vera 的网页源码里取出“机型 → 固件表”（被注释掉的机型不算）。取不到返回 null */
    public static Map<String, VeraFw> parseVeraPage(String html) {
        String s = html == null ? "" : html;
        int i = s.indexOf("const resolutions"), j = i < 0 ? -1 : s.indexOf("const result", i);
        if (i < 0 || j < 0) return null;
        Map<String, String> code2id = new LinkedHashMap<String, String>();
        for (Map.Entry<String, VeraFw> e : veraFw.entrySet()) code2id.put(e.getValue().code, e.getKey());
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        String cur = null;
        for (String line : s.substring(i, j).split("\n")) {
            String t = line.trim();
            if (t.startsWith("//")) continue;
            Matcher m = PAGE_MODEL.matcher(t);
            if (m.find() && !m.group(1).equals("firmwares")) cur = m.group(1).toLowerCase(Locale.US);
            Matcher f = PAGE_FW.matcher(t);
            if (f.find() && cur != null) {
                List<String> l = out.get(cur);
                if (l == null) { l = new ArrayList<String>(); out.put(cur, l); }
                l.add(f.group(1));
            }
        }
        Map<String, VeraFw> res = new LinkedHashMap<String, VeraFw>();
        for (Map.Entry<String, List<String>> e : out.entrySet()) {
            String id = code2id.containsKey(e.getKey()) ? code2id.get(e.getKey()) : e.getKey();
            res.put(id, new VeraFw(e.getKey(), e.getValue()));
        }
        return res.isEmpty() ? null : res;
    }

    public static final class VeraBook {
        public final String url, name, fw, title;
        /** false = 表里没有这个固件，用的是比它旧的里面最近的一个（不保证成功） */
        public final boolean exact;
        VeraBook(String url, String name, String fw, boolean exact, String title) { this.url = url; this.name = name; this.fw = fw; this.exact = exact; this.title = title; }
    }

    /** Véra 书：机型 id + 固件 → 下载地址等；固件不在表里但在表的范围内时用比它旧的里面最近的一个。不支持返回 null */
    public static VeraBook veraBook(String modelId, String fwText) {
        VeraFw e = modelId == null ? null : veraFw.get(modelId);
        String fw = parseFirmware(fwText);
        if (e == null || fw.isEmpty() || e.fws.isEmpty()) return null;
        List<String> sorted = new ArrayList<String>(e.fws);
        Collections.sort(sorted, new java.util.Comparator<String>() { @Override public int compare(String a, String b) { return cmpVer(b, a); } });
        String use = null;
        for (String x : sorted) if (cmpVer(x, fw) == 0) { use = x; break; }
        boolean exact = use != null;
        if (use == null) {
            if (cmpVer(fw, sorted.get(0)) > 0 || cmpVer(fw, sorted.get(sorted.size() - 1)) < 0) return null;
            for (String x : sorted) if (cmpVer(x, fw) < 0) { use = x; break; }
            if (use == null) return null;
        }
        String name = (e.code + "-" + use + "-jb.azw3").toLowerCase(Locale.US);
        return new VeraBook(VERA_BOOKS + name, name, use, exact, "Véra（" + e.code.toUpperCase(Locale.US) + " " + use + "）");
    }

    /** 表里最高的固件（“比所有方法都新”的提示用） */
    public static String veraMax() {
        String m = "0";
        for (VeraFw v : veraFw.values()) for (String f : v.fws) if (cmpVer(f, m) > 0) m = f;
        return m;
    }

    /** 越狱用的书（越狱后要删的）：spidercat.azw3、fontcal.azw3、&lt;代号&gt;-&lt;固件&gt;-jb.azw3（只认这几种，免得删到用户自己的书） */
    public static boolean isJbBook(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.US);
        return n.equals("spidercat.azw3") || n.equals("fontcal.azw3") || n.matches("^[a-z0-9]+-\\d+(\\.\\d+)+-jb\\.azw3$");
    }

    /** documents 里要删的越狱用的书（连同 Kindle 给它建的 .sdr 文件夹） */
    public static List<Entry> jbBookCleanup(List<Entry> docs) {
        List<Entry> r = new ArrayList<Entry>();
        if (docs == null) return r;
        for (Entry e : docs) {
            boolean sdr = e.folder && e.name.toLowerCase(Locale.US).endsWith(".sdr");
            String n = sdr ? e.name.substring(0, e.name.length() - 4) + ".azw3" : e.name;
            if ((sdr || !e.folder) && isJbBook(n)) r.add(e);
        }
        return r;
    }

    // ------------------------------------------------------------------ 方法表
    public static final class Method {
        public final String id, name, lo, hi, page, desc;
        public final int auto;
        final List<String> models;
        /** 适不适用按 Véra 固件表判断（不看 lo / hi） */
        final boolean table;
        Method(String id, String name, int auto, String lo, String hi, List<String> models, String page, String desc) { this(id, name, auto, lo, hi, models, page, desc, false); }
        Method(String id, String name, int auto, String lo, String hi, List<String> models, String page, String desc, boolean table) {
            this.id = id; this.name = name; this.auto = auto; this.lo = lo; this.hi = hi; this.models = models; this.page = page; this.desc = desc; this.table = table;
        }
        public String range() { return ("0".equals(lo) ? "" : lo + " – ") + hi; }
        public String autoText() {
            if (auto == AUTO_FULL) return VERA.equals(id) ? "自动准备（两本书都由手机下载放好），你在 Kindle 上设一下字体再点开书" : "自动准备，你只要在 Kindle 上点开一本书";
            if (auto == AUTO_PARTIAL) return "半自动：手机做准备，另一本书要在 Kindle 浏览器里下载";
            return "不能自动，照教程手动做";
        }
        /** 要放进 documents 的书（文件名、下载地址）；只给教程的方法返回 null */
        public String bookName() { return SPIDERCAT.equals(id) ? "spidercat.azw3" : VERA.equals(id) ? "fontcal.azw3" : null; }
        public String bookUrl() { return SPIDERCAT.equals(id) ? SPIDERCAT_URL : VERA.equals(id) ? FONTCAL_URL : null; }
    }

    private static List<String> plus(List<String> a, String... more) { List<String> r = new ArrayList<String>(a); r.addAll(Arrays.asList(more)); return r; }

    public static final List<Method> METHODS;
    static {
        List<String> all = plus(NEW_MTP, "kpw4", "old");
        List<Method> m = new ArrayList<Method>();
        // 顺序就是优先级：≤5.19.5 先 SpiderCat，更新的用 Véra（按固件表），Shadow 备选
        m.add(new Method(SPIDERCAT, "SpiderCat", AUTO_FULL, "5.16.3", "5.19.5", plus(NEW_MTP, "kpw4"), "https://kindlemodding.org/jailbreaking/SpiderCat/", ""));
        m.add(new Method(VERA, "Véra", AUTO_FULL, "5.17.1", "5.20.3", NEW_MTP, "https://kindlemodding.org/jailbreaking/Vera/", "", true));
        m.add(new Method(SHADOW, "Shadow", AUTO_GUIDE, "5.19.4", "5.19.6", NEW_MTP, "https://kindlemodding.org/jailbreaking/Shadow/", "适用于 5.19.4–5.19.6 的较新机型，步骤较多，请照教程手动操作。"));
        m.add(new Method(SANCTUARY, "Sanctuary", AUTO_GUIDE, "5.16.4", "5.18.3", all, "https://kindlemodding.org/jailbreaking/Sanctuary/", "固件 5.16.4–5.18.3 可用，请照教程手动做。"));
        m.add(new Method(WINTERBREAK, "WinterBreak", AUTO_GUIDE, "5.6.1", "5.18.0.2", all, "https://kindlemodding.org/jailbreaking/WinterBreak/", "较老的固件（5.18.0.2 及以前）可用，需要在 Kindle 商店页面操作，请照教程手动做。"));
        m.add(new Method(LEGACY, "老固件越狱", AUTO_GUIDE, "0", "5.6", all, "https://kindlemodding.org/jailbreaking/Legacy/index.html", "5.6 及更老的固件有专门的老方法，请照教程手动做。"));
        METHODS = Collections.unmodifiableList(m);
    }

    public static Method method(String id) {
        for (Method m : METHODS) if (m.id.equals(id)) return m;
        return null;
    }

    // ------------------------------------------------------------------ 固件号
    private static final Pattern FW = Pattern.compile("(?:^|[^\\d.])(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{1,3}))?(?:\\.(\\d{1,3}))?(?:\\.(\\d{1,3}))?(?!\\d)");

    /** "Kindle 5.16.2.1.1 (4182990002)" → "5.16.2.1.1"；取不到返回 "" */
    public static String parseFirmware(String text) {
        if (text == null) return "";
        StringBuilder b = new StringBuilder(" ");
        for (char c : text.toCharArray()) {
            if (c >= '０' && c <= '９') c = (char) (c - '０' + '0');
            else if (c == '．' || c == '。') c = '.';
            b.append(c);
        }
        Matcher m = FW.matcher(b);
        while (m.find()) {
            int major = Integer.parseInt(m.group(1));
            if (major < 2 || major > 9) continue;
            StringBuilder v = new StringBuilder();
            for (int i = 1; i <= 5; i++) {
                if (m.group(i) == null) break;
                if (v.length() > 0) v.append('.');
                v.append(Integer.parseInt(m.group(i)));
            }
            return v.toString();
        }
        return "";
    }

    private static int[] parts(String v) {
        String[] s = v.split("\\.");
        int[] r = new int[s.length];
        for (int i = 0; i < s.length; i++) { try { r[i] = Integer.parseInt(s[i]); } catch (NumberFormatException e) { r[i] = 0; } }
        return r;
    }

    public static int cmpVer(String a, String b) {
        int[] x = parts(a), y = parts(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = (i < x.length ? x[i] : 0) - (i < y.length ? y[i] : 0);
            if (d != 0) return d < 0 ? -1 : 1;
        }
        return 0;
    }

    /** lo ≤ fw ≤ hi；上限按前缀算（hi = 5.19.5 时 5.19.5.0.1 也算） */
    public static boolean inRange(String fw, String lo, String hi) {
        if (cmpVer(fw, lo) < 0) return false;
        int n = parts(hi).length;
        int[] f = parts(fw);
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < Math.min(n, f.length); i++) { if (i > 0) t.append('.'); t.append(f[i]); }
        return cmpVer(t.toString(), hi) <= 0;
    }

    // ------------------------------------------------------------------ 推荐
    public static final class Rec {
        /** needModel / needFw / none / auto / guide */
        public String kind;
        public String primary, fw = "", reason = "";
        public boolean limited;
        public final List<String> options = new ArrayList<String>();
        /** Véra 可用时它的书 */
        public VeraBook vera;
    }

    /** model = models.js 的机型 id（pw6 / kt5 / ks2 …；Véra 要按它查固件表） */
    public static Rec recommend(String model, String fwText) {
        Rec r = new Rec();
        String key = jbKey(model);
        if (key.isEmpty()) { r.kind = "needModel"; r.reason = "先选你的 Kindle 机型。"; return r; }
        if ("nojb".equals(key)) { r.kind = "none"; r.reason = "Kindle Scribe 3 和 Scribe Colorsoft 目前还没有公开可用的越狱方法。如果你的机器以前已经越狱过，可以直接去安装。"; return r; }
        String fw = parseFirmware(fwText);
        if (fw.isEmpty()) { r.kind = "needFw"; r.reason = "需要知道固件版本才能选越狱方法。"; return r; }
        r.fw = fw;
        if ("new".equals(key)) { r.kind = "none"; r.reason = "这款 Kindle 比较新，目前还没有确认可用的越狱方法。请关注官网越狱指南的更新。"; return r; }
        for (Method m : METHODS) {
            if (!m.models.contains(key)) continue;
            if (m.table ? veraBook(model, fw) != null : inRange(fw, m.lo, m.hi)) r.options.add(m.id);
        }
        if (r.options.isEmpty()) {
            r.kind = "none";
            String top = veraMax();
            r.reason = cmpVer(fw, top) > 0
                ? "固件 " + fw + " 比所有已知越狱方法支持的都新（目前最高到 " + top + "），暂时没法越狱。请不要再升级，关注官网越狱指南。"
                : "没有找到适合这个机型和固件 " + fw + " 的越狱方法，请看官网越狱指南。";
            return r;
        }
        r.primary = r.options.get(0);
        r.kind = method(r.primary).auto == AUTO_GUIDE ? "guide" : "auto";
        r.limited = SPIDERCAT.equals(r.primary) && "kpw4".equals(key);
        if (r.options.contains(VERA)) r.vera = veraBook(model, fw);
        return r;
    }

    /** 能自动准备的方法（不是只给教程的） */
    public static List<String> autoOptions(Rec r) {
        List<String> l = new ArrayList<String>();
        for (String id : r.options) if (method(id).auto != AUTO_GUIDE) l.add(id);
        return l;
    }

    /** 这个方法要放进 documents 的书：{文件名, 下载地址}；只给教程的方法为空 */
    public static List<String[]> books(String methodId, VeraBook vb) {
        List<String[]> l = new ArrayList<String[]>();
        if (SPIDERCAT.equals(methodId)) l.add(new String[] { "spidercat.azw3", SPIDERCAT_URL });
        else if (VERA.equals(methodId)) {
            l.add(new String[] { "fontcal.azw3", FONTCAL_URL });
            if (vb != null) l.add(new String[] { vb.name, vb.url });
        }
        return l;
    }

    // ------------------------------------------------------------------ 占位文件
    public static final long TARGET = 70 * MB, MIN_FREE = 50 * MB, MAX_FREE = 90 * MB;
    /** 每个占位文件最大 1 GB（老机型是 FAT32，单文件不能超过 4 GB；分块也方便取消） */
    public static long partSize = 1024 * MB;
    public static final String FILLER_BASE = "VeraDroid-越狱占位";
    private static final Pattern FILLER = Pattern.compile("^VeraDroid-越狱占位(?:-(\\d+))?\\.dat$");

    public static final class FillPlan {
        /** unknown / low / skip / fill */
        public String action;
        public long bytes, after;
        public final List<Long> parts = new ArrayList<Long>();
    }

    public static FillPlan fillerPlan(long free) {
        FillPlan p = new FillPlan();
        if (free < 0) { p.action = "unknown"; return p; }
        p.after = free;
        if (free < MIN_FREE) { p.action = "low"; return p; }
        if (free <= MAX_FREE) { p.action = "skip"; return p; }
        p.action = "fill";
        p.bytes = (free - TARGET) / MB * MB;
        for (long left = p.bytes; left > 0; left -= partSize) p.parts.add(Math.min(partSize, left));
        p.after = free - p.bytes;
        return p;
    }

    public static boolean isFiller(String name) { return name != null && FILLER.matcher(name).matches(); }
    public static int fillerIndex(String name) {
        Matcher m = FILLER.matcher(name == null ? "" : name);
        if (!m.matches()) return 0;
        return m.group(1) == null ? 1 : Integer.parseInt(m.group(1));
    }
    public static String fillerName(int i) { return FILLER_BASE + (i > 1 ? "-" + i : "") + ".dat"; }

    public static List<String> nextFillerNames(List<String> existing, int count) {
        Set<String> used = new HashSet<String>(existing == null ? Collections.<String>emptyList() : existing);
        List<String> out = new ArrayList<String>();
        for (int i = 1; out.size() < count && i < 10000; i++) if (!used.contains(fillerName(i))) out.add(fillerName(i));
        return out;
    }

    // ------------------------------------------------------------------ 文件清单
    public static final class Entry {
        public final String name;
        public final long size;
        public final boolean folder;
        public Entry(String name, long size, boolean folder) { this.name = name == null ? "" : name; this.size = size; this.folder = folder; }
    }

    /** 根目录里要删的：*.bin 文件和 update.bin.tmp.partial（文件或文件夹） */
    public static List<Entry> binCleanup(List<Entry> root) {
        List<Entry> r = new ArrayList<Entry>();
        if (root == null) return r;
        for (Entry e : root) {
            String n = e.name.toLowerCase(Locale.US);
            if (n.equals("update.bin.tmp.partial") || (!e.folder && n.endsWith(".bin"))) r.add(e);
        }
        return r;
    }

    public static final class Sign {
        public final String where, name, why;
        Sign(String where, String name, String why) { this.where = where; this.name = name; this.why = why; }
        public String path() { return "documents".equals(where) ? "documents/" + name : name; }
    }

    public static final class State {
        public boolean veradroid;
        public final List<Sign> signs = new ArrayList<Sign>();
        public final List<Entry> fillers = new ArrayList<Entry>();
        public boolean jailbroken() { return !signs.isEmpty(); }
        public long fillerBytes() { long s = 0; for (Entry e : fillers) s += e.size; return s; }
    }

    private static String rootSign(String n) {
        String l = n.toLowerCase(Locale.US);
        if (l.equals("extensions")) return "KUAL 扩展文件夹 extensions";
        if (l.equals("mkk") || l.equals("kmc") || l.equals("libkh")) return "越狱组件文件夹";
        if (l.equals("kpm") || l.equals(".kpm")) return "KPM 包管理器";
        if (l.equals("koreader")) return "KOReader";
        if (l.equals("mrpackages")) return "MRPI 安装器文件夹";
        if (l.contains("hotfix")) return "hotfix 相关文件";
        if (l.matches("^(jb|jailbreak)(\\.sh)?$")) return "越狱脚本";
        if (l.equals("emergency.sh")) return "越狱自救脚本 emergency.sh";
        return null;
    }

    private static String docSign(Entry e) {
        String l = e.name.toLowerCase(Locale.US);
        if (l.contains("hotfix")) return "hotfix 入口";
        if (l.startsWith("kual") && l.endsWith(".azw2")) return "KUAL 启动器";
        if (l.contains("kpm")) return "KPM 入口";
        if (!e.folder && l.endsWith(".sh")) return "书库脚本入口（.sh）";
        return null;
    }

    /** 根据 USB 能看到的文件判断有没有 VeraDroid、像不像已经越狱。看不到痕迹不代表没越狱。 */
    public static State detect(List<Entry> root, List<Entry> docs) {
        State s = new State();
        if (root != null) for (Entry e : root) {
            String l = e.name.toLowerCase(Locale.US);
            if (l.equals("veradroid") || l.equals("veradroid-mini")) s.veradroid = true;
            if (isFiller(e.name)) { s.fillers.add(e); continue; }
            if (l.endsWith(".azw3") || l.endsWith(".bin") || l.equals("update.bin.tmp.partial")) continue;
            String why = rootSign(e.name);
            if (why != null) s.signs.add(new Sign("root", e.name, why));
        }
        if (docs != null) for (Entry e : docs) {
            String l = e.name.toLowerCase(Locale.US);
            if (l.startsWith("veradroid") || l.endsWith(".sdr")) continue;
            String why = docSign(e);
            if (why != null) s.signs.add(new Sign("documents", e.name, why));
        }
        return s;
    }

    public static final class After {
        /** yes / maybe / unknown */
        public String verdict;
        public final List<Sign> fresh = new ArrayList<Sign>();
        public final List<String> newRoot = new ArrayList<String>();
        public State state;
        public List<Entry> bins;
    }

    /** 重启回来后和越狱前的清单（根目录名字、documents 名字）比 */
    public static After judgeAfter(List<String> beforeRoot, List<String> beforeDocs, List<Entry> root, List<Entry> docs) {
        After a = new After();
        Set<String> had = new HashSet<String>();
        if (beforeRoot != null) had.addAll(beforeRoot);
        if (beforeDocs != null) for (String d : beforeDocs) had.add("documents/" + d);
        a.state = detect(root, docs);
        for (Sign s : a.state.signs) if (!had.contains(s.path())) a.fresh.add(s);
        if (root != null) for (Entry e : root) {
            String l = e.name.toLowerCase(Locale.US);
            if (had.contains(e.name) || isFiller(e.name) || l.startsWith(".") || l.endsWith(".sdr") || l.endsWith(".azw3") || l.endsWith(".bin") || l.endsWith(".partial")
                || l.equals("system") || l.equals("audible") || l.equals("fonts") || l.equals("voice") || l.equals("documents")) continue;
            a.newRoot.add(e.name);
        }
        a.verdict = !a.fresh.isEmpty() ? "yes" : (!a.state.signs.isEmpty() || !a.newRoot.isEmpty()) ? "maybe" : "unknown";
        a.bins = binCleanup(root);
        return a;
    }

    /** 下载下来的书是不是像样（不是网页 / 被拦截的错误页） */
    public static boolean looksLikeBook(byte[] b) {
        if (b == null || b.length < 2048) return false;
        int i = 0;
        while (i < b.length && i < 64 && (b[i] == ' ' || b[i] == '\n' || b[i] == '\r' || b[i] == '\t')) i++;
        return b[i] != '<';
    }
}
