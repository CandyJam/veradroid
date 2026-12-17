package com.veradroid.manager;

import android.app.Activity;
import android.widget.LinearLayout;

import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KindleApi;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Fs 的小工具：拷贝、遍历、读小文件。 */
final class FsUtil {
    private FsUtil() { }

    /** 当前连接能不能按路径读写（数据线）；不能返回 null */
    static Fs fs() {
        Store s = Conn.get();
        return s instanceof Fs ? (Fs) s : null;
    }

    /** 页面开头：没连 / 是 Wi-Fi 时写一句说明，返回 null */
    static Fs need(Activity a, LinearLayout body, String wifiNote) {
        Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线连接。"); return null; }
        if (!(s instanceof Fs)) { Ui.para(body, wifiNote != null ? wifiNote : "这个功能要用数据线连接（Wi-Fi 下看不到这些文件夹）。请拔掉 Wi-Fi 连接，用数据线连上 Kindle 再来。"); return null; }
        Ui.para(body, "连接：" + s.label()).setTextColor(Ui.SUB);
        return (Fs) s;
    }

    /** in → out；关 in 不关 out */
    static void pump(InputStream in, OutputStream out, long len, KindleApi.Progress p) throws IOException {
        try {
            byte[] b = new byte[65536];
            long done = 0;
            int k;
            while ((k = in.read(b)) > 0) {
                out.write(b, 0, k);
                done += k;
                if (p != null) p.update(done, len);
            }
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    static byte[] readBytes(Fs fs, String path, long max) throws IOException {
        KFile f = fs.stat(path);
        if (f == null) return null;
        if (f.size > max) throw new IOException(path + " 太大了（" + Ui.size(f.size) + "）");
        ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.max(16, f.size));
        fs.read(path, bo, null);
        return bo.toByteArray();
    }

    /** 小文本文件；没有返回 null，读不了也返回 null */
    static String readText(Fs fs, String path) {
        try {
            byte[] b = readBytes(fs, path, 64 * 1024);
            return b == null ? null : new String(b, "UTF-8").trim();
        } catch (Exception e) {
            return null;
        }
    }

    static void writeBytes(Fs fs, String path, byte[] b) throws IOException {
        fs.write(path, new ByteArrayInputStream(b), b.length, null);
    }

    interface Filter { boolean want(KFile f); }

    /** 递归列出 dir 下的文件（filter 对文件夹返回 false 就不进去）；limit 个以后停，返回是否数完 */
    static boolean walk(Fs fs, String dir, Filter filter, List<KFile> out, int limit) throws IOException {
        List<KFile> ls = fs.ls(dir);
        if (ls == null) return true;
        for (KFile f : ls) {
            if (out.size() >= limit) return false;
            if (filter != null && !filter.want(f)) continue;
            if (f.folder) { if (!walk(fs, f.path, filter, out, limit)) return false; }
            else out.add(f);
        }
        return true;
    }

    static List<KFile> files(Fs fs, String dir, Filter filter) throws IOException {
        List<KFile> r = new ArrayList<KFile>();
        walk(fs, dir, filter, r, 100000);
        return r;
    }
}
