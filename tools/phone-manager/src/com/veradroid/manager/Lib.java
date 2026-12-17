package com.veradroid.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.veradroid.manager.core.BookKey;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 手机这边的书架：书放在应用自己的目录（files/books），阅读位置存在 SharedPreferences。 */
final class Lib {
    private Lib() { }

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "books");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lib", Context.MODE_PRIVATE); }

    static List<File> books(Context c) {
        File[] fs = dir(c).listFiles();
        List<File> r = new ArrayList<File>();
        if (fs == null) return r;
        for (File f : fs) if (f.isFile() && !f.getName().startsWith(".")) r.add(f);
        final SharedPreferences p = prefs(c);
        java.util.Collections.sort(r, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                long ta = Math.max(a.lastModified(), p.getLong("open:" + a.getName(), 0)), tb = Math.max(b.lastModified(), p.getLong("open:" + b.getName(), 0));
                return Long.compare(tb, ta);
            }
        });
        return r;
    }

    /** 书的 key（缓存：名字 + 大小 + 修改时间不变就不重算）。 */
    static String key(Context c, File f) throws IOException {
        SharedPreferences p = prefs(c);
        String ck = "key:" + f.getName() + ":" + f.length() + ":" + f.lastModified();
        String k = p.getString(ck, null);
        if (k != null) return k;
        k = BookKey.of(f);
        p.edit().putString(ck, k).apply();
        return k;
    }

    static File findByKey(Context c, String key) {
        for (File f : books(c)) {
            try { if (key.equals(key(c, f))) return f; } catch (IOException ignored) { }
        }
        return null;
    }

    /** 不和已有的书重名的文件。 */
    static File target(Context c, String name) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || name.startsWith(".")) name = "book" + name;
        File f = new File(dir(c), name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; ; i++) { File g = new File(dir(c), base + " (" + i + ")" + ext); if (!g.exists()) return g; }
    }

    /** 阅读位置：字符偏移、百分比、时间。 */
    static void savePos(Context c, String key, int offset, double pct) {
        prefs(c).edit().putInt("pos:" + key, offset).putFloat("pct:" + key, (float) pct).putLong("ts:" + key, System.currentTimeMillis()).apply();
    }
    static int pos(Context c, String key) { return prefs(c).getInt("pos:" + key, -1); }
    static double pct(Context c, String key) { return prefs(c).getFloat("pct:" + key, -1f); }
    static long ts(Context c, String key) { return prefs(c).getLong("ts:" + key, 0); }
    static void markSynced(Context c, String key, long ts) { prefs(c).edit().putLong("synced:" + key, ts).apply(); }
    static long synced(Context c, String key) { return prefs(c).getLong("synced:" + key, 0); }

    /** 从系统文件选择器拿到的文件名和大小。 */
    static String[] nameSize(Context c, Uri u) {
        String name = null;
        long size = -1;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(u, new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE }, null, null, null);
            if (cur != null && cur.moveToFirst()) {
                name = cur.getString(0);
                if (!cur.isNull(1)) size = cur.getLong(1);
            }
        } catch (Exception ignored) {
        } finally { if (cur != null) cur.close(); }
        if (name == null) { name = u.getLastPathSegment(); if (name == null) name = "book"; int s = name.lastIndexOf('/'); if (s >= 0) name = name.substring(s + 1); }
        return new String[] { name, String.valueOf(size) };
    }

    static final String[] BOOK_MIMES = { "application/epub+zip", "text/plain", "application/pdf", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook", "application/octet-stream", "*/*" };

    static boolean looksBook(String name) {
        String n = name.toLowerCase();
        for (String e : new String[] { ".epub", ".txt", ".mobi", ".azw", ".azw3", ".kfx", ".pdf", ".prc", ".doc", ".docx", ".rtf", ".html", ".htm", ".fb2", ".cbz", ".cbr", ".zip" })
            if (n.endsWith(e)) return true;
        return false;
    }
}
