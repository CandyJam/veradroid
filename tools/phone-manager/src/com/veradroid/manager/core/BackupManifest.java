package com.veradroid.manager.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 备份 zip 的分类和 manifest.json。zip 里每个文件的路径就是它在 Kindle 上相对根目录的路径（如 documents/三体.epub），
 * 外加根目录一个 manifest.json：{"v":1,"app":"VeraDroid 管家","created":毫秒,"device":…,"cats":[…],"files":[{"path","size","cat"}]}。
 * 恢复时只认白名单前缀下的路径，不认 .. 和绝对路径。
 */
public final class BackupManifest {
    public static final String NAME = "manifest.json";
    public static final String BOOKS = "books", CLIPPINGS = "clippings", PROGRESS = "progress", VDBACKUP = "vdbackup", SAVER = "saver", FONTS = "fonts", DICT = "dict";
    public static final String[] CATS = { BOOKS, CLIPPINGS, PROGRESS, VDBACKUP, SAVER, FONTS, DICT };
    public static final String[] CAT_NAMES = { "书", "标注（My Clippings.txt）", "阅读进度", "VeraDroid 设置备份", "屏保", "字体", "词典" };

    private BackupManifest() { }

    public static String catName(String cat) {
        for (int i = 0; i < CATS.length; i++) if (CATS[i].equals(cat)) return CAT_NAMES[i];
        return cat;
    }

    /** 这一类要从哪些地方找（相对根目录；可能是文件夹也可能是单个文件） */
    public static String[] roots(String cat) {
        if (BOOKS.equals(cat)) return new String[] { KPaths.DOCS };
        if (CLIPPINGS.equals(cat)) return new String[] { KPaths.CLIPPINGS };
        if (PROGRESS.equals(cat)) return new String[] { KPaths.VDSYNC };
        if (VDBACKUP.equals(cat)) return new String[] { KPaths.BACKUP };
        if (SAVER.equals(cat)) return new String[] { KPaths.SAVER };
        if (FONTS.equals(cat)) return new String[] { KPaths.VD_FONTS, KPaths.K_FONTS };
        if (DICT.equals(cat)) return new String[] { KPaths.DICT };
        return new String[0];
    }

    /** 遍历时：这个文件 / 文件夹要不要（文件夹返回 false = 不往里走） */
    public static boolean wants(String cat, String rel, boolean folder) {
        String low = rel.toLowerCase(Locale.US);
        String name = low.substring(low.lastIndexOf('/') + 1);
        if (BOOKS.equals(cat)) {
            if (folder) return !name.startsWith(".") && !low.equals("documents/dict") && !name.endsWith(".sdr");
            return !name.startsWith(".") && KPaths.isBook(name) && !low.equals("documents/my clippings.txt");
        }
        if (CLIPPINGS.equals(cat)) return low.equals("documents/my clippings.txt");
        if (PROGRESS.equals(cat)) return low.startsWith("documents/.vdsync") && !name.endsWith(".tmp");
        if (VDBACKUP.equals(cat)) return folder ? false : (name.endsWith(".tgz") || name.endsWith(".tar.gz")) && !name.startsWith(".");
        if (SAVER.equals(cat)) return folder ? false : !name.startsWith(".") && KPaths.isImage(name);
        if (FONTS.equals(cat)) return folder ? !name.startsWith(".") : !name.startsWith(".") && KPaths.isFont(name);
        if (DICT.equals(cat)) return !name.startsWith(".");
        return false;
    }

    /** 路径属于哪一类（恢复时显示用）；不在白名单里返回 null */
    public static String catOf(String rel) {
        if (!safePath(rel)) return null;
        String low = rel.toLowerCase(Locale.US);
        if (low.equals("documents/my clippings.txt")) return CLIPPINGS;
        if (low.startsWith("documents/.vdsync/")) return PROGRESS;
        if (low.startsWith("documents/dict/")) return DICT;
        if (low.startsWith("documents/")) return BOOKS;
        if (low.startsWith("veradroid/backup/")) return VDBACKUP;
        if (low.startsWith("veradroid/screensaver/")) return SAVER;
        if (low.startsWith("veradroid/fonts/") || low.startsWith("fonts/")) return FONTS;
        return null;
    }

    private static final String[] ALLOWED = { "documents/", "veradroid/backup/", "veradroid/screensaver/", "veradroid/fonts/", "fonts/" };

    /** 恢复时能不能写这个路径：白名单前缀、没有 .. / 绝对路径 / 反斜杠 / 控制字符、不是安装脚本 */
    public static boolean safePath(String rel) {
        if (rel == null || rel.isEmpty() || rel.length() > 400) return false;
        if (rel.startsWith("/") || rel.contains("\\") || rel.contains(":") || rel.endsWith("/")) return false;
        for (int i = 0; i < rel.length(); i++) if (rel.charAt(i) < 0x20 || rel.charAt(i) == 0x7f) return false;
        for (String seg : rel.split("/")) if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) return false;
        String low = rel.toLowerCase(Locale.US);
        if (low.endsWith(".sh")) return false;
        for (String a : ALLOWED) if (low.startsWith(a)) return true;
        return false;
    }

    public static final class Entry {
        public final String path, cat;
        public final long size;
        public Entry(String path, long size, String cat) { this.path = path; this.size = size; this.cat = cat; }
    }

    public static String write(List<Entry> files, List<String> cats, String device, long created) {
        List<Object> fs = new ArrayList<Object>();
        for (Entry e : files) fs.add(Json.map("path", e.path, "size", e.size, "cat", e.cat));
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("v", 1L);
        m.put("app", "VeraDroid 管家");
        m.put("created", created);
        m.put("device", device == null ? "" : device);
        m.put("cats", new ArrayList<Object>(cats));
        m.put("files", fs);
        return Json.write(m);
    }

    public static final class Parsed {
        public long created;
        public String device = "";
        public final List<Entry> files = new ArrayList<Entry>();
    }

    /** 读 manifest.json；格式不对抛 IllegalArgumentException。不安全的路径直接丢掉。 */
    public static Parsed parse(String json) {
        Map<String, Object> m = Json.obj(Json.parse(json));
        if (m == null || Json.num(m, "v", 0) != 1) throw new IllegalArgumentException("不是 VeraDroid 管家做的备份");
        Parsed p = new Parsed();
        p.created = Json.num(m, "created", 0);
        p.device = Json.str(m, "device", "");
        List<Object> fs = Json.arr(m.get("files"));
        if (fs != null) for (Object o : fs) {
            Map<String, Object> f = Json.obj(o);
            if (f == null) continue;
            String path = Json.str(f, "path", "");
            String cat = catOf(path);
            if (cat == null) continue;
            p.files.add(new Entry(path, Json.num(f, "size", -1), cat));
        }
        return p;
    }

    public static String zipName(long ts) {
        return "Kindle备份-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(ts)) + ".zip";
    }

    /** 各类合计 {文件数, 字节数}，按 CATS 顺序 */
    public static long[][] totals(List<Entry> files) {
        long[][] t = new long[CATS.length][2];
        for (Entry e : files) for (int i = 0; i < CATS.length; i++) if (CATS[i].equals(e.cat)) { t[i][0]++; t[i][1] += Math.max(0, e.size); }
        return t;
    }
}
