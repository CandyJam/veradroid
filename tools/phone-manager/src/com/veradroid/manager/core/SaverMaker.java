package com.veradroid.manager.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * 屏保制作的纯逻辑：机型分辨率、裁切 / 留白的矩形计算、转 8 位灰度（可提亮 / 加对比）、自己写 8 位灰度 PNG
 * （安卓的 Bitmap.compress 只能出彩色 PNG，墨水屏用灰度 PNG 小一半多、saver.sh 直接画）。
 */
public final class SaverMaker {
    private SaverMaker() { }

    // ------------------------------------------------------------------ 分辨率（竖屏 宽 x 高）
    private static final String[][] RES = {
        { "pw2", "758x1024" }, { "kt2", "600x800" }, { "kt3", "600x800" }, { "kt4", "600x800" },
        { "kv", "1072x1448" }, { "pw3", "1072x1448" }, { "oa1", "1072x1448" }, { "pw4", "1072x1448" },
        { "oa2", "1264x1680" }, { "oa3", "1264x1680" },
        { "pw5", "1236x1648" }, { "kt5", "1072x1448" }, { "kt6", "1072x1448" },
        { "ks", "1860x2480" }, { "ks2", "1860x2480" },
        { "pw6", "1264x1680" }, { "cs", "1264x1680" }, { "pw7", "1264x1680" }, { "kt7", "1072x1448" },
        { "ks3", "1860x2480" }, { "ksc", "1860x2480" },
    };

    /** 常见分辨率（认不出机型时让用户选） */
    public static final String[] COMMON = { "1264x1680", "1236x1648", "1072x1448", "1860x2480", "758x1024", "600x800" };
    public static final String[] COMMON_NAME = {
        "1264×1680（PW6 / Colorsoft / Oasis 2·3）", "1236×1648（PW5）", "1072×1448（PW3 / PW4 / KT5 / KT6 / Voyage）",
        "1860×2480（Scribe）", "758×1024（PW2）", "600×800（入门款 KT4 及更老）" };

    /** 机型 id（Health.modelId）→ {宽, 高}；不知道返回 null */
    public static int[] resolution(String modelId) {
        if (modelId == null) return null;
        for (String[] r : RES) if (r[0].equals(modelId)) return parse(r[1]);
        return null;
    }

    public static int[] parse(String wxh) {
        String[] p = wxh.toLowerCase().split("[x×*]");
        return new int[] { Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()) };
    }

    // ------------------------------------------------------------------ 矩形
    /** 居中铺满：原图里要裁出来的部分 {x, y, w, h}（宽高比和屏幕一样） */
    public static int[] cover(int sw, int sh, int dw, int dh) {
        if (sw <= 0 || sh <= 0) return new int[] { 0, 0, 0, 0 };
        // sw/sh 比 dw/dh 宽 → 裁左右
        if ((long) sw * dh > (long) sh * dw) {
            int w = (int) Math.round((double) sh * dw / dh);
            return new int[] { (sw - w) / 2, 0, w, sh };
        }
        int h = (int) Math.round((double) sw * dh / dw);
        return new int[] { 0, (sh - h) / 2, sw, h };
    }

    /** 完整显示加白边：图在屏幕上的位置 {x, y, w, h} */
    public static int[] fit(int sw, int sh, int dw, int dh) {
        if (sw <= 0 || sh <= 0) return new int[] { 0, 0, dw, dh };
        if ((long) sw * dh > (long) sh * dw) {
            int h = Math.max(1, (int) Math.round((double) sh * dw / sw));
            return new int[] { 0, (dh - h) / 2, dw, h };
        }
        int w = Math.max(1, (int) Math.round((double) sw * dh / sh));
        return new int[] { (dw - w) / 2, 0, w, dh };
    }

    /** 原图很大时先按 2 的幂缩小解码（BitmapFactory 的 inSampleSize）：缩完仍不小于目标 */
    public static int sampleSize(int sw, int sh, int dw, int dh) {
        int s = 1;
        while (sw / (s * 2) >= dw && sh / (s * 2) >= dh) s *= 2;
        return s;
    }

    // ------------------------------------------------------------------ 灰度
    /** ARGB 像素 → 0..255 灰度（透明部分当白底）；brighten 提亮（伽马 0.8），contrast 自动拉开对比（去掉最暗 / 最亮各 1%） */
    public static byte[] gray(int[] argb, boolean brighten, boolean contrast) {
        int n = argb.length;
        int[] g = new int[n];
        for (int i = 0; i < n; i++) {
            int p = argb[i];
            int a = (p >>> 24) & 0xff, r = (p >> 16) & 0xff, gg = (p >> 8) & 0xff, b = p & 0xff;
            int y = (r * 299 + gg * 587 + b * 114 + 500) / 1000;
            y = (y * a + 255 * (255 - a) + 127) / 255;
            g[i] = y;
        }
        if (contrast && n > 0) {
            int[] hist = new int[256];
            for (int v : g) hist[v]++;
            int cut = n / 100, lo = 0, hi = 255, acc = 0;
            for (int v = 0; v < 256; v++) { acc += hist[v]; if (acc > cut) { lo = v; break; } }
            acc = 0;
            for (int v = 255; v >= 0; v--) { acc += hist[v]; if (acc > cut) { hi = v; break; } }
            if (hi - lo >= 16 && (lo > 0 || hi < 255)) {
                for (int i = 0; i < n; i++) g[i] = clamp((g[i] - lo) * 255 / (hi - lo));
            }
        }
        byte[] r = new byte[n];
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) lut[v] = brighten ? clamp((int) Math.round(255 * Math.pow(v / 255.0, 0.8))) : v;
        for (int i = 0; i < n; i++) r[i] = (byte) lut[g[i]];
        return r;
    }

    private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

    // ------------------------------------------------------------------ PNG（8 位灰度，color type 0）
    public static byte[] png(byte[] gray, int w, int h) throws IOException {
        if (gray.length != w * h) throw new IllegalArgumentException("像素数不对");
        ByteArrayOutputStream raw = new ByteArrayOutputStream(w * h + h);
        // 每行用 Sub 过滤（照片压得比不过滤小不少，算得也快）
        byte[] line = new byte[w + 1];
        for (int y = 0; y < h; y++) {
            line[0] = 1;
            int o = y * w;
            line[1] = gray[o];
            for (int x = 1; x < w; x++) line[x + 1] = (byte) (gray[o + x] - gray[o + x - 1]);
            raw.write(line, 0, line.length);
        }
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(raw.toByteArray());
        d.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        while (!d.finished()) { int k = d.deflate(buf); z.write(buf, 0, k); }
        d.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A });
        byte[] ihdr = new byte[13];
        be32(ihdr, 0, w);
        be32(ihdr, 4, h);
        ihdr[8] = 8;   // 位深
        ihdr[9] = 0;   // 灰度
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", z.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void be32(byte[] b, int o, int v) { b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >>> 16); b[o + 2] = (byte) (v >>> 8); b[o + 3] = (byte) v; }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        byte[] len = new byte[4];
        be32(len, 0, data.length);
        out.write(len);
        byte[] t = type.getBytes("US-ASCII");
        out.write(t);
        out.write(data);
        CRC32 c = new CRC32();
        c.update(t);
        c.update(data);
        byte[] crc = new byte[4];
        be32(crc, 0, (int) c.getValue());
        out.write(crc);
    }

    // ------------------------------------------------------------------ 文件名
    /** 屏保文件名：原名去扩展名 + .png；和已有的重名就加 (1)、(2)；不用 default.png（saver.sh 保留名） */
    public static String outName(String src, List<String> existing) {
        String b = KPaths.safeName(KPaths.base(src == null ? "" : src), "屏保");
        if (b.equalsIgnoreCase("default")) b = "default-1";
        List<String> low = new ArrayList<String>();
        if (existing != null) for (String e : existing) low.add(e.toLowerCase());
        String n = b + ".png";
        for (int i = 1; low.contains(n.toLowerCase()); i++) n = b + " (" + i + ").png";
        return n;
    }
}
