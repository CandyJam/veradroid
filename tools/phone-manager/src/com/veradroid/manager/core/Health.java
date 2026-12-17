package com.veradroid.manager.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 体检的纯逻辑：机型 → 安装包系列（和电脑助手 tools/pc-manager/src/core/models.js 同一张表）、
 * 每一项给“正常 / 建议处理”和一句话说明、空间占用分类。网络请求和读 Kindle 文件在界面那边做，这里只做判断。
 */
public final class Health {
    public static final String SITE = "https://veradroid.wenjin.jp";
    public static final String PW6 = "pw6", K49 = "k49", LEGACY = "legacy", MINI = "mini";
    public static final long MB = 1048576L, GB = 1024 * MB;

    private Health() { }

    // ------------------------------------------------------------------ 机型（models.js 的 TABLE：id、名称、家族）
    private static final String[][] TABLE = {
        { "pw2", "Paperwhite 2", LEGACY }, { "kt2", "入门款 7 代（KT2）", LEGACY }, { "kv", "Voyage", LEGACY },
        { "pw3", "Paperwhite 3", LEGACY }, { "oa1", "Oasis 1", LEGACY }, { "kt3", "入门款 8 代（KT3）", LEGACY },
        { "oa2", "Oasis 2", LEGACY }, { "oa3", "Oasis 3", LEGACY }, { "pw4", "Paperwhite 4", LEGACY }, { "kt4", "入门款 2019（KT4）", LEGACY },
        { "pw5", "Paperwhite 5", K49 }, { "kt5", "入门款 2022（KT5）", K49 }, { "ks", "Scribe", K49 }, { "kt6", "入门款 2024（KT6）", K49 },
        { "ks2", "Scribe 2", K49 }, { "pw6", "Paperwhite 6", PW6 }, { "cs", "Colorsoft", PW6 }, { "ks3", "Scribe 3", PW6 },
        { "ksc", "Scribe Colorsoft", PW6 }, { "pw7", "Paperwhite 7", PW6 }, { "kt7", "入门款 2026（KT7）", PW6 },
    };
    private static final Map<String, String[]> BY_ID = new HashMap<String, String[]>();
    static { for (String[] t : TABLE) BY_ID.put(t[0], t); }

    /** veradroid/model 的内容（如 "pw6"）、/api/overview 的 model、或 "... (pw6)" → 机型 id；认不出返回 null（models.js fromId） */
    public static String modelId(String text) {
        String t = text == null ? "" : text.trim().toLowerCase(Locale.US);
        if (t.isEmpty()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(([a-z0-9]+)\\)\\s*$").matcher(t);
        String id = (m.find() ? m.group(1) : t).replaceAll("[^a-z0-9]", "");
        if (BY_ID.containsKey(id)) return id;
        if (id.equals("colorsoft")) return "cs";
        if (id.equals("ko3")) return "oa3";
        if (id.equals("legacy") || id.equals("imx41")) return LEGACY;
        return null;
    }

    public static String modelName(String id) {
        if (id == null) return "";
        if (id.equals(LEGACY)) return "老机型";
        String[] t = BY_ID.get(id);
        return t == null ? id : t[1];
    }

    // ------------------------------------------------------------------ 序列号 → 机型（models.js 的代码表）
    private static final String[][] CODES = {
        { "pw2", "D4 5A D5 D6 D7 D8 F2 17 60 F4 F9 62 61 5F" },
        { "kt2", "C6 DD" },
        { "kv", "13 54 2A 4F 52 53" },
        { "pw3", "0G1 0G2 0G4 0G5 0G6 0G7 0KB 0KC 0KD 0KE 0KF 0KG 0LK 0LL" },
        { "oa1", "0GC 0GD 0GR 0GS 0GT 0GU" },
        { "kt3", "0K9 0KA 0DU" },
        { "oa2", "0LM 0LN 0LP 0LQ 0P1 0P2 0P6 0P7 0P8 0S1 0S2 0S3 0S4 0S7 0SA" },
        { "oa3", "11L 0WQ 0WP 0WN 0WM 0WL" },
        { "pw4", "0PP 0T1 0T2 0T3 0T4 0T5 0T6 0T7 0TJ 0TK 0TL 0TM 0TN 102 103 16Q 16R 16S 16T 16U 16V" },
        { "kt4", "10L 0WF 0WG 0WH 0WJ 0VB" },
        { "pw5", "1Q0 1PX 1VD 21A 2BJ 2DK 1LG 219 2BH" },
        { "kt5", "22D 25T 23A 2AQ 2AP 1XH 22C" },
        { "ks", "27J 2BL 263 227 2BM 23L 23M 270" },
        { "kt6", "A89 3L2 3L3 3L4 3L5 3L6 3KM" },
        { "ks2", "3V0 3V1 3X5 3UV 3X4 3X3 41E 410 3XE" },
        { "pw6", "33W 33X 346 349 3H3 3H5 3H8 3HA 3J5 3JS" },
        { "cs", "3H2 3H4 3H6 3H7 3H9 3JT 3J6 455 456 4EP 34X 3HB" },
        { "ks3", "4PG 4PE 4PL 4F8 4FA 454" },
        { "ksc", "4VX 4PF 4PH 4F9 4FB 46P" },
        { "pw7", "5R0 5R1 5R2 5R3 5R4 5R5 65N 65P 65Q" },
        { "kt7", "6HQ 6HR 6HN 6HP 5W6 5W5 56T 56S 56U 56V" }
    };
    private static final Map<String, String> BY_CODE = new HashMap<String, String>();
    static { for (String[] c : CODES) for (String x : c[1].split("\\s+")) BY_CODE.put(x, c[0]); }

    /** 序列号里的机型代码：B / 9 开头的老格式取第 3–4 位，否则取第 4–6 位 */
    public static String codeOf(String serial) {
        String s = serial == null ? "" : serial.replaceAll("[^0-9A-Za-z]", "").toUpperCase(Locale.US);
        if (s.length() < 6) return "";
        if (s.charAt(0) == 'B' || s.charAt(0) == '9') return s.substring(2, 4);
        return s.substring(3, 6);
    }

    /** 序列号（MTP 设备信息里的）→ 机型 id；认不出返回 null */
    public static String fromSerial(String serial) { return BY_CODE.get(codeOf(serial)); }

    /** 机型 id → 安装包系列 pw6 / k49 / legacy；不知道返回 null */
    public static String family(String id) {
        if (id == null) return null;
        if (id.equals(LEGACY)) return LEGACY;
        String[] t = BY_ID.get(id);
        return t == null ? null : t[2];
    }

    /** 查最新版用的地址（docs/manager-0.3-spec.md：bootstrap-pw6.json / bootstrap-k49.json / bootstrap-legacy.json 的 version；Mini 看 mini-latest.json 的 build） */
    public static String latestUrl(String family) {
        if (MINI.equals(family)) return SITE + "/static/mini-latest.json";
        if (family == null) return null;
        return SITE + "/static/bootstrap-" + family + ".json";
    }

    public static String latestField(String family) { return MINI.equals(family) ? "build" : "version"; }

    // ------------------------------------------------------------------ 检查项
    public static final class Check {
        public final String id, title;
        public final boolean ok;
        public final String value, note;
        /** 建议删掉的文件（相对根目录）；没有可一键处理的为空 */
        public final List<String> fix = new ArrayList<String>();
        public long fixBytes;
        Check(String id, String title, boolean ok, String value, String note) { this.id = id; this.title = title; this.ok = ok; this.value = value; this.note = note; }
        public String verdict() { return ok ? "正常" : "建议处理"; }
    }

    public static final class Input {
        /** 剩余空间；不知道 -1 */
        public long free = -1;
        /** system/version.txt 的内容或 /api/overview 的 firmware（原文，这里解析） */
        public String firmware;
        /** 机型文字（veradroid/model 或 USB 设备名） */
        public String model;
        /** 装着的 VeraDroid 版本（veradroid/version）；没装为空 */
        public String installed;
        public boolean mini;
        /** 有 veradroid 文件夹（版本号读不到时用） */
        public boolean vdFolder;
        public String miniVersion;
        /** 网站上的最新版；查不到为 null */
        public String latest;
        /** 根目录清单；Wi-Fi 时为 null（看不到根目录） */
        public List<KFile> root;
    }

    public static List<Check> run(Input in) {
        List<Check> r = new ArrayList<Check>();
        String id = modelId(in.model);
        String name = id != null ? modelName(id) : (in.model == null || in.model.trim().isEmpty() ? "没认出来" : in.model.trim());
        r.add(new Check("model", "型号", true, name, id != null ? "安装包系列：" + family(id) : "认不出具体型号不影响使用；装了 VeraDroid 后会认得更准。"));

        String fw = Jailbreak.parseFirmware(in.firmware == null ? "" : in.firmware);
        r.add(new Check("fw", "固件", true, fw.isEmpty() ? "读不到" : fw, fw.isEmpty() ? "没读到 system/version.txt，不影响使用。" : "Kindle 系统版本。"));

        r.add(freeCheck(in.free, notEmpty(in.installed) || in.mini));
        r.add(versionCheck(in));

        if (in.root != null) {
            List<Jailbreak.Entry> es = new ArrayList<Jailbreak.Entry>();
            for (KFile f : in.root) es.add(new Jailbreak.Entry(f.name, f.size, f.folder));
            List<Jailbreak.Entry> bins = Jailbreak.binCleanup(es);
            Check b;
            if (bins.isEmpty()) b = new Check("bin", "系统升级包", true, "没有", "根目录里没有自动下载的升级包。");
            else {
                b = new Check("bin", "系统升级包", false, bins.size() + " 个", "Kindle 自动下载了系统升级包，装上会把越狱堵死、VeraDroid 也用不了，建议删掉。");
                for (Jailbreak.Entry e : bins) { b.fix.add(e.name); b.fixBytes += Math.max(0, e.size); }
            }
            r.add(b);
            Check f = new Check("filler", "越狱占位文件", true, "没有", "没有越狱时留下的占位文件。");
            long sz = 0;
            List<String> names = new ArrayList<String>();
            for (KFile k : in.root) if (!k.folder && Jailbreak.isFiller(k.name)) { names.add(k.name); sz += Math.max(0, k.size); }
            if (!names.isEmpty()) {
                f = new Check("filler", "越狱占位文件", false, names.size() + " 个，" + mb(sz), "越狱时为了占满空间写的文件还在，白占空间，建议删掉。");
                f.fix.addAll(names);
                f.fixBytes = sz;
            }
            r.add(f);
        }
        return r;
    }

    static Check freeCheck(long free, boolean vd) {
        if (free < 0) return new Check("free", "剩余空间", true, "读不到", "这次没读到剩余空间。");
        String v = mb(free);
        if (free < 300 * MB) return new Check("free", "剩余空间", false, v, "空间快满了，Kindle 可能会变慢、存不了新书，建议删掉不看的书或旧备份。");
        if (vd && free < GB) return new Check("free", "剩余空间", false, v, "更新 VeraDroid 一般要留 1 GB 左右，建议先腾点空间。");
        return new Check("free", "剩余空间", true, v, "够用。");
    }

    static Check versionCheck(Input in) {
        boolean full = notEmpty(in.installed);
        if (!full && !in.mini && in.vdFolder) return new Check("ver", "VeraDroid 版本", true, "已装（读不到版本号）", "有 veradroid 文件夹，但读不到 veradroid/version，没法和网站比。");
        if (!full && !in.mini) return new Check("ver", "VeraDroid 版本", true, "没装", "这台 Kindle 上没有 VeraDroid；要装的话点“一键安装 / 更新”。");
        String cur = full ? in.installed.trim() : (notEmpty(in.miniVersion) ? in.miniVersion.trim() : "");
        String what = full ? "" : "Mini ";
        if (!notEmpty(in.latest)) return new Check("ver", "VeraDroid 版本", true, what + (cur.isEmpty() ? "已装" : cur), "查不到网站上的最新版（手机没网？），稍后再看。");
        if (cur.isEmpty()) return new Check("ver", "VeraDroid 版本", true, what + "已装", "网站最新版 " + in.latest.trim() + "。");
        if (Jailbreak.cmpVer(cur, in.latest.trim()) < 0)
            return new Check("ver", "VeraDroid 版本", false, what + cur, "有新版 " + in.latest.trim() + "，可以在“一键安装 / 更新”里更新。");
        return new Check("ver", "VeraDroid 版本", true, what + cur, "已经是最新版。");
    }

    private static boolean notEmpty(String s) { return s != null && !s.trim().isEmpty(); }

    public static String mb(long b) {
        if (b < 0) return "未知";
        if (b >= GB) return String.format(Locale.US, "%.2f GB", b / (double) GB);
        if (b >= MB) return String.format(Locale.US, "%.0f MB", b / (double) MB);
        return String.format(Locale.US, "%.0f KB", b / 1024.0);
    }

    // ------------------------------------------------------------------ 空间占用
    public static final String[] SPACE = { "books", "program", "data", "backup", "other" };
    public static final String[] SPACE_NAME = { "书（documents）", "VeraDroid 程序", "VeraDroid 数据（system/veradroid）", "VeraDroid 备份", "其他" };

    /** 一个文件（相对根目录）算哪一类，返回 SPACE 的下标 */
    public static int spaceCat(String rel) {
        String p = rel.toLowerCase(Locale.US);
        if (p.equals("documents") || p.startsWith("documents/")) return 0;
        if (p.startsWith("veradroid/backup/") || p.equals("veradroid/backup")) return 3;
        if (p.equals("veradroid") || p.startsWith("veradroid/") || p.equals("veradroid-mini") || p.startsWith("veradroid-mini/")) return 1;
        if (p.equals("system/veradroid") || p.startsWith("system/veradroid/")) return 2;
        return 4;
    }

    /** 根据分类合计给建议（partial = 文件太多没数完） */
    public static Check spaceCheck(long[] t, boolean partial) {
        long total = 0;
        for (long x : t) total += x;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < SPACE.length; i++) sb.append(SPACE_NAME[i]).append("：").append(mb(t[i])).append(i < SPACE.length - 1 ? "\n" : "");
        String v = (partial ? "约 " : "") + mb(total);
        if (t[3] > GB) {
            Check c = new Check("space", "空间占用", false, v, "VeraDroid 的备份占了 " + mb(t[3]) + "，可以在 Kindle 上 VeraDroid 设置 › 已备份的数据 里删掉旧的。\n" + sb);
            return c;
        }
        return new Check("space", "空间占用", true, v, sb.toString());
    }
}
