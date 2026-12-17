package com.veradroid.home;

import android.content.Context;
import android.content.res.Configuration;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.HashSet;
import java.util.Locale;

/**
 * 界面语言（docs/i18n.md）。中文是源语言：界面代码照旧写中文，上屏出口（Ui.text / Ui.button / VeraToast / VeraDialog /
 * Blocks 里直接 setText 的地方）调 L.t，按中文原文查 assets/i18n/en.txt、ja.txt。中文模式直接返回原文，不加载词条。
 *
 * 设置：SharedPreferences “i18n” 的 lang = auto | zh | en | ja。auto = 跟随 Android 系统语言（出厂是 zh-CN，所以老用户不变）。
 * 选了具体语言：同时改 Android 系统语言（第三方应用跟着换）、写宿主 settings.conf 的 VD_LANG（宿主屏幕提示只显示这一种）。
 */
final class L {
    static final String[] CODES = { "auto", "zh", "en", "ja" };
    /** 语言名用各自的语言写，谁都认得出自己的语言。 */
    static final String[] NAMES = { "跟随系统 · Auto", "简体中文", "English", "日本語" };

    private static volatile String lang = "zh";
    private static volatile I18nTable table;
    private static volatile boolean inited;
    private static Context app;
    /** 打开后把查不到的中文追加到 /sdcard/VeraDroid/i18n-missing.txt（补词条用）。 */
    private static volatile boolean logMiss;
    private static final HashSet<String> missed = new HashSet<String>();

    private L() { }

    static void init(Context c) {
        if (c == null) return;
        app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        String pref = pref(app);
        String l = resolve(pref, Locale.getDefault());
        logMiss = Store.prefs(app, "i18n").getBoolean("log_missing", false);
        load(l);
        inited = true;
    }

    static String pref(Context c) {
        try { return Store.prefs(c, "i18n").getString("lang", "auto"); } catch (Throwable e) { return "auto"; }
    }

    /** auto → 看系统语言：zh* 中文，ja* 日文，其它英文。 */
    static String resolve(String pref, Locale sys) {
        if ("zh".equals(pref) || "en".equals(pref) || "ja".equals(pref)) return pref;
        String s = sys == null ? "zh" : sys.getLanguage();
        if (s == null || s.length() == 0 || s.startsWith("zh")) return "zh";
        if (s.startsWith("ja")) return "ja";
        return "en";
    }

    static String lang() { return lang; }

    static boolean zh() { return "zh".equals(lang); }

    private static void load(String l) {
        if ("zh".equals(l)) { table = null; lang = "zh"; return; }
        I18nTable t = read(l);
        if ("ja".equals(l)) { t.colon = "："; t.fallback = read("en"); }
        table = t;
        lang = l;
    }

    private static I18nTable read(String l) {
        I18nTable t = new I18nTable();
        if (app == null) return t;
        InputStreamReader r = null;
        try {
            r = new InputStreamReader(app.getAssets().open("i18n/" + l + ".txt"), "UTF-8");
            t.load(r);
        } catch (Throwable ignored) {
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        return t;
    }

    /** 上屏前过一道。null / 中文模式 / 没有中文字的原样返回；查不到返回原文。 */
    static String t(String s) {
        if (s == null || table == null) return s;
        String r = table.lookup(s);
        if (r != null) return r;
        if (logMiss && I18nTable.hasCjk(s)) miss(s);
        return s;
    }

    static CharSequence t(CharSequence s) {
        if (s == null || table == null || !(s instanceof String)) return s;   // Spannable 之类保留样式，不翻
        return t((String) s);
    }

    static String[] t(String[] a) {
        if (a == null || table == null) return a;
        String[] o = new String[a.length];
        for (int i = 0; i < a.length; i++) o[i] = t(a[i]);
        return o;
    }

    /** 带变量的句子：L.f("已下载 {0} 本", n)。先按整句（含 {0}）查表，再把变量填进去。 */
    static String f(String zh, Object... args) {
        String s = t(zh);
        for (int i = 0; i < args.length; i++) s = s.replace("{" + i + "}", String.valueOf(args[i]));
        return s;
    }

    /** 日期格式用的 Locale：中文 CHINA（“周三”“下午”），英文 US，日文 JAPAN。 */
    static java.util.Locale locale() {
        if ("en".equals(lang)) return java.util.Locale.US;
        if ("ja".equals(lang)) return java.util.Locale.JAPAN;
        return java.util.Locale.CHINA;
    }

    /** 代码里写的是中文日期格式（"M月d日 EEE"）：英文换成习惯写法，日文大多照用。其余格式原样返回。 */
    static String datePattern(String zh) {
        if ("en".equals(lang)) {
            if ("M月d日 EEE".equals(zh)) return "EEE, MMM d";
            if ("M月d日 HH:mm".equals(zh)) return "MMM d, HH:mm";
            if ("M月d日".equals(zh)) return "MMM d";
            if ("a h:mm".equals(zh)) return "h:mm a";
        } else if ("ja".equals(lang)) {
            if ("M月d日 EEE".equals(zh)) return "M月d日（EEE）";
        }
        return zh;
    }

    /** new SimpleDateFormat(L.datePattern(p), L.locale()) 的简写。 */
    static java.text.SimpleDateFormat dateFormat(String zhPattern) {
        return new java.text.SimpleDateFormat(datePattern(zhPattern), locale());
    }

    private static void miss(String s) {
        synchronized (missed) {
            if (!missed.add(s) || missed.size() > 5000) return;
        }
        try {
            File d = new File("/sdcard/VeraDroid");
            d.mkdirs();
            FileOutputStream o = new FileOutputStream(new File(d, "i18n-missing.txt"), true);
            o.write((s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t") + "\n").getBytes("UTF-8"));
            o.close();
        } catch (Throwable ignored) { }
    }

    /**
     * 换语言：存设置；选了具体语言就改 Android 系统语言（触发所有应用按新语言重建）并告诉宿主。
     * 调用方负责之后重建自己的界面（a.recreate() 或重新搭页面）。
     */
    static void set(Context c, String code) {
        if (c == null) return;
        if (!inited) init(c);
        Store.prefs(c, "i18n").edit().putString("lang", code).commit();
        String l = resolve(code, Locale.getDefault());
        if (!"auto".equals(code)) setSystemLocale(code);
        // default = 删掉这一项（宿主提示中英都显示）
        try { HostLink.settings("VD_LANG=" + ("auto".equals(code) ? "default" : l) + "\n"); } catch (Throwable ignored) { }
        load(l);
    }

    static void setLogMissing(Context c, boolean on) {
        Store.prefs(c, "i18n").edit().putBoolean("log_missing", on).apply();
        logMiss = on;
    }

    /** Android 7.1：ActivityManagerNative.getDefault().updatePersistentConfiguration（要 CHANGE_CONFIGURATION，桌面是 platform 签名）。 */
    private static void setSystemLocale(String code) {
        Locale loc = "en".equals(code) ? Locale.US : "ja".equals(code) ? Locale.JAPAN : Locale.SIMPLIFIED_CHINESE;
        try {
            Object am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
            Configuration cfg = (Configuration) am.getClass().getMethod("getConfiguration").invoke(am);
            Class<?> ll = Class.forName("android.os.LocaleList");
            Object list = ll.getConstructor(Locale[].class).newInstance((Object) new Locale[] { loc });
            Configuration.class.getMethod("setLocales", ll).invoke(cfg, list);
            Configuration.class.getField("userSetLocale").setBoolean(cfg, true);
            am.getClass().getMethod("updatePersistentConfiguration", Configuration.class).invoke(am, cfg);
        } catch (Throwable ignored) { }
    }

    /** 测试 / 预览用：直接塞一张表。 */
    static void setTableForTest(String l, I18nTable t) { lang = l; table = t; inited = true; }
}
