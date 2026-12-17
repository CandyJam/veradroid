package com.veradroid.manager.core;

import java.util.Locale;

/**
 * Kindle 上 VeraDroid 用到的路径（相对 USB 看到的根目录 /mnt/us），来自 host/pw6/boot/lib/*.sh 和 VeraHome 源码：
 * afterboot.sh（apps）、saver.sh（screensaver）、backup.sh（backup）、BookNotes.java（/sdcard/VeraDroid/notes）。
 */
public final class KPaths {
    public static final String VD = "veradroid", VD_MINI = "veradroid-mini";
    public static final String APPS = "veradroid/apps";
    public static final String SAVER = "veradroid/screensaver";
    public static final String VD_FONTS = "veradroid/fonts";
    public static final String K_FONTS = "fonts";
    public static final String BACKUP = "veradroid/backup";
    public static final String VD_VERSION = "veradroid/version", VD_MODEL = "veradroid/model", MINI_VERSION = "veradroid-mini/version";
    public static final String DOCS = "documents";
    public static final String DICT = "documents/dict";
    public static final String CLIPPINGS = "documents/My Clippings.txt";
    public static final String VDSYNC = "documents/.vdsync";
    public static final String FW = "system/version.txt";
    public static final String SYS_VD = "system/veradroid";
    /** VeraDroid 自带阅读器导出的笔记（安卓 /sdcard/VeraDroid/notes = 宿主 system/veradroid/data/media/0/VeraDroid/notes） */
    public static final String VD_NOTES = "system/veradroid/data/media/0/VeraDroid/notes";

    private KPaths() { }

    public static String join(String dir, String name) {
        if (dir == null || dir.isEmpty()) return name;
        return dir.endsWith("/") ? dir + name : dir + "/" + name;
    }

    public static String parent(String path) {
        int s = path.lastIndexOf('/');
        return s < 0 ? "" : path.substring(0, s);
    }

    public static String ext(String name) {
        int d = name.lastIndexOf('.');
        return d <= 0 ? "" : name.substring(d + 1).toLowerCase(Locale.US);
    }

    public static String base(String name) {
        int d = name.lastIndexOf('.');
        return d <= 0 ? name : name.substring(0, d);
    }

    public static boolean isFont(String n) { String e = ext(n); return e.equals("ttf") || e.equals("otf") || e.equals("ttc"); }
    public static boolean isApk(String n) { return ext(n).equals("apk"); }
    public static boolean isImage(String n) {
        String e = ext(n);
        return e.equals("png") || e.equals("jpg") || e.equals("jpeg") || e.equals("bmp") || e.equals("gif") || e.equals("webp");
    }

    private static final String[] BOOK_EXT = { "epub", "txt", "mobi", "azw", "azw3", "azw4", "kfx", "pdf", "prc", "pdb", "doc", "docx", "rtf", "html", "htm", "fb2", "cbz", "cbr" };

    public static boolean isBook(String n) {
        String e = ext(n);
        for (String b : BOOK_EXT) if (b.equals(e)) return true;
        return false;
    }

    /** 能当文件 / 文件夹名的字符串（去掉 / \ : * ? " < > | 和控制字符，不以点开头，最长 80 字） */
    public static String safeName(String s, String fallback) {
        String r = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (r.startsWith(".")) r = r.substring(1);
        while (r.endsWith(".") || r.endsWith(" ")) r = r.substring(0, r.length() - 1);
        if (r.length() > 80) r = r.substring(0, 80).trim();
        return r.isEmpty() ? fallback : r;
    }

    /** veradroid/apps 里的 APK 名：只用 ASCII [A-Za-z0-9._-]（afterboot.sh 用 shell 处理，和 VeraHome Transfer.safeApkName 同规则） */
    public static String safeApkName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.toLowerCase(Locale.US).endsWith(".apk")) s = s.substring(0, s.length() - 4);
        if (s.length() > 64) s = s.substring(0, 64);
        s = s.replaceAll("\\.{2,}", ".");
        while (s.startsWith(".")) s = s.substring(1);
        while (s.endsWith(".") || s.endsWith("_") || s.endsWith("-")) s = s.substring(0, s.length() - 1);
        if (s.replace("_", "").isEmpty()) s = "app-" + (System.currentTimeMillis() % 1000000L);
        return s + ".apk";
    }
}
