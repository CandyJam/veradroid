package com.veradroid.manager.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 机型 → 用哪个安装包、放哪个脚本。规则来自官网安装向导（templates/install.html + static/install-picker.js）、
 * Mini 页（templates/mini.html）和 static/ 下的 bootstrap*.json / mini-latest.json：
 * <ul>
 * <li>pw6 系（PW6 / PW7 / Colorsoft / Scribe Colorsoft）：/VeraDroid.zip → VeraDroid.sh</li>
 * <li>k49 系（PW5 / KT5 / KT6 / Scribe 2022·2024）：/static/VeraDroid-Experimental.zip → VeraDroid-Experimental.sh</li>
 * <li>legacy 系（PW2 / PW3 / PW4 / KT4 / Voyage / Oasis）：/static/VeraDroid-Legacy.zip → VeraDroid-Legacy.sh</li>
 * <li>更新完整版：同一个 zip 里的 VeraDroid-Update.sh</li>
 * <li>Mini（三个系通用，装和更新都是它）：/static/VeraDroid-Mini.zip → VeraDroid-Mini-Install.sh</li>
 * </ul>
 */
public final class Installer {
    public static final String SITE = "https://veradroid.wenjin.jp";

    public static final String TIER_PW6 = "pw6", TIER_K49 = "k49", TIER_LEGACY = "legacy";

    public enum Edition { FULL, MINI }
    public enum Action { INSTALL, UPDATE }

    public static final class Model {
        public final String name, tier, hint;
        /** 数据线连接方式：true = MTP（新机型），false = U 盘（老机型） */
        public final boolean mtp;
        Model(String name, String tier, boolean mtp, String hint) { this.name = name; this.tier = tier; this.mtp = mtp; this.hint = hint; }
        @Override public String toString() { return name; }
    }

    /** 与官网安装向导的机型按钮一一对应（顺序也一样）。 */
    public static final List<Model> MODELS;
    static {
        List<Model> m = new ArrayList<Model>();
        m.add(new Model("Paperwhite 6（2024）", TIER_PW6, true, "正式支持"));
        m.add(new Model("Paperwhite 7（2026）", TIER_PW6, true, "正式支持"));
        m.add(new Model("Colorsoft / Scribe Colorsoft", TIER_PW6, true, "和 PW6 用同一个安装包"));
        m.add(new Model("Paperwhite 5（2021）", TIER_K49, true, "实验支持"));
        m.add(new Model("入门款 2022 / 2024（KT5 / KT6）", TIER_K49, true, "实验支持"));
        m.add(new Model("Scribe（2022 / 2024）", TIER_K49, true, "实验支持"));
        m.add(new Model("Paperwhite 4 / 入门款 KT4", TIER_LEGACY, false, "老机型测试"));
        m.add(new Model("Oasis 2 / Oasis 3", TIER_LEGACY, false, "老机型测试"));
        m.add(new Model("Paperwhite 2 / 3 / Voyage", TIER_LEGACY, false, "老机型测试；Mini 不支持 2 GB 版 PW2"));
        MODELS = Collections.unmodifiableList(m);
    }

    public static final class Plan {
        public final Model model;
        public final Edition edition;
        public final Action action;
        /** 要下载的 zip */
        public final String zipUrl;
        /** zip 里要放进 documents 的脚本 */
        public final String script;
        /** 查最新版本号用的 json 和字段 */
        public final String versionUrl, versionField;
        Plan(Model m, Edition e, Action a, String zipUrl, String script, String versionUrl, String versionField) {
            model = m; edition = e; action = a; this.zipUrl = zipUrl; this.script = script; this.versionUrl = versionUrl; this.versionField = versionField;
        }
        public String editionName() { return edition == Edition.MINI ? "VeraDroid Mini（极简版）" : "VeraDroid 完整版"; }
    }

    private Installer() { }

    public static String zipFor(String tier, Edition e) {
        if (e == Edition.MINI) return SITE + "/static/VeraDroid-Mini.zip";
        if (TIER_K49.equals(tier)) return SITE + "/static/VeraDroid-Experimental.zip";
        if (TIER_LEGACY.equals(tier)) return SITE + "/static/VeraDroid-Legacy.zip";
        return SITE + "/VeraDroid.zip";
    }

    public static String installScript(String tier, Edition e) {
        if (e == Edition.MINI) return "VeraDroid-Mini-Install.sh";
        if (TIER_K49.equals(tier)) return "VeraDroid-Experimental.sh";
        if (TIER_LEGACY.equals(tier)) return "VeraDroid-Legacy.sh";
        return "VeraDroid.sh";
    }

    public static Plan plan(Model m, Edition e, Action a) {
        String script;
        if (e == Edition.MINI) script = "VeraDroid-Mini-Install.sh";            // Mini 重新运行安装脚本就是原地更新
        else if (a == Action.UPDATE) script = "VeraDroid-Update.sh";
        else script = installScript(m.tier, e);
        String vurl, vfield;
        if (e == Edition.MINI) { vurl = SITE + "/static/mini-latest.json"; vfield = "build"; }
        else if (TIER_K49.equals(m.tier)) { vurl = SITE + "/static/bootstrap-k49.json"; vfield = "version"; }
        else if (TIER_LEGACY.equals(m.tier)) { vurl = SITE + "/static/bootstrap-legacy.json"; vfield = "version"; }
        else { vurl = SITE + "/static/bootstrap.json"; vfield = "version"; }
        return new Plan(m, e, a, zipFor(m.tier, e), script, vurl, vfield);
    }

    /** 按数据线类型给个默认机型（只是建议，用户可改）：U 盘 → 老机型，MTP → PW6。 */
    public static int suggest(boolean mtp, String usbModel) {
        String s = usbModel == null ? "" : usbModel.toLowerCase();
        if (!mtp) return 6;
        if (s.contains("colorsoft")) return 2;
        if (s.contains("scribe")) return 5;
        return 0;
    }

    /** 从版本 json 里取版本号；取不到返回 ""。 */
    public static String versionOf(String json, String field) {
        try {
            Map<String, Object> m = Json.obj(Json.parse(json));
            return Json.str(m, field, "");
        } catch (Exception e) {
            return "";
        }
    }

    /** 从 zip 里取出某个文件（不区分大小写匹配文件名，忽略目录）。最多 2 MiB。没有返回 null。 */
    public static byte[] extract(InputStream zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(zip);
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            String n = e.getName();
            int s = n.lastIndexOf('/');
            if (s >= 0) n = n.substring(s + 1);
            if (e.isDirectory() || !n.equalsIgnoreCase(name)) continue;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int k;
            while ((k = z.read(b)) > 0) {
                bo.write(b, 0, k);
                if (bo.size() > 2 * 1024 * 1024) throw new IOException("脚本大得不正常");
            }
            return bo.toByteArray();
        }
        return null;
    }

    /** 脚本在 Kindle 书库里显示的名字（文件头 "# Name: …"）；没有就用文件名去掉 .sh。 */
    public static String shelfName(byte[] script, String fileName) {
        if (script != null) {
            String head = new String(script, 0, Math.min(script.length, 4096), Charset.forName("UTF-8"));
            for (String line : head.split("\n")) {
                String l = line.trim();
                if (l.startsWith("# Name:")) {
                    String v = l.substring(7).trim();
                    if (v.length() > 0) return v;
                }
            }
        }
        String n = fileName == null ? "" : fileName;
        return n.toLowerCase().endsWith(".sh") ? n.substring(0, n.length() - 3) : n;
    }

    /** 粗略检查下载下来的确实是 shell 脚本（防止下到错误页面）。 */
    public static boolean looksLikeScript(byte[] b) {
        if (b == null || b.length < 10) return false;
        String head = new String(b, 0, Math.min(b.length, 64), Charset.forName("UTF-8"));
        return head.startsWith("#!") || head.startsWith("# ");
    }
}
