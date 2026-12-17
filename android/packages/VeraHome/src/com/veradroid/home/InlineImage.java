package com.veradroid.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.style.ReplacementSpan;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 正文里夹在字中间的图（公式、分数、生僻字图，#288）：跟着文字排，按字号缩放，不单独占一页。
 * 尺寸只取决于图片本身的像素大小和字号（第一次用到时一次读完这一章所有行内图的尺寸，之后都从缓存取），
 * 分页时量的和显示时画的大小一样。位图在第一次画到时后台读，读好了重画这一页。
 */
final class InlineImage {
    private InlineImage() { }

    /** 一本书的图片尺寸和位图缓存（阅读器每本书一个）。 */
    static final class Store {
        final File book;
        private final Map<String, int[]> dims = new HashMap<String, int[]>();
        private final android.util.LruCache<String, Bitmap> bitmaps = new android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) {
            @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
        };
        private final java.util.Set<String> loading = new java.util.HashSet<String>();
        /** 位图读好后在主线程调（让正文重画） */
        Runnable onLoaded;
        final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

        Store(File book) { this.book = book; }

        /** 图片像素尺寸 {w, h}；读不出来是 {0, 0}。第一次缺的时候把这一章（text）里所有行内图的尺寸一次读完 */
        int[] dims(String text, Epub.Img im) {
            synchronized (dims) { int[] d = dims.get(im.src); if (d != null) return d; }
            List<Epub.Img> all = Epub.inlineAll(text);
            Map<String, int[]> got = new HashMap<String, int[]>();
            for (Epub.Img g : all) {
                synchronized (dims) { if (dims.containsKey(g.src)) continue; }
                if (got.containsKey(g.src)) continue;
                got.put(g.src, bounds(g.src));
            }
            if (!got.containsKey(im.src)) { synchronized (dims) { if (!dims.containsKey(im.src)) got.put(im.src, bounds(im.src)); } }
            synchronized (dims) {
                for (Map.Entry<String, int[]> e : got.entrySet()) if (!dims.containsKey(e.getKey())) dims.put(e.getKey(), e.getValue());
                return dims.get(im.src);
            }
        }

        private int[] bounds(String src) {
            try {
                byte[] b = Epub.readBytes(book, src, 4 * 1024 * 1024);
                if (b == null) return new int[] { 0, 0 };
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(b, 0, b.length, o);
                return new int[] { Math.max(0, o.outWidth), Math.max(0, o.outHeight) };
            } catch (Throwable t) { return new int[] { 0, 0 }; }
        }

        Bitmap bitmap(final String src, final int w, final int h) {
            final String key = src + "@" + w + "x" + h;
            Bitmap b = bitmaps.get(key);
            if (b != null && !b.isRecycled()) return b;
            synchronized (loading) { if (!loading.add(key)) return null; }
            new Thread(new Runnable() { @Override public void run() {
                Bitmap bm = null;
                try {
                    byte[] d = Epub.readBytes(book, src, 4 * 1024 * 1024);
                    if (d != null) {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(d, 0, d.length, o);
                        int ss = 1;
                        while (o.outWidth / (ss * 2) >= w && o.outHeight / (ss * 2) >= h) ss *= 2;
                        o = new BitmapFactory.Options();
                        o.inSampleSize = ss;   // 公式图多是透明底黑字：用 ARGB_8888（RGB_565 会把透明变成黑）
                        bm = BitmapFactory.decodeByteArray(d, 0, d.length, o);
                    }
                } catch (Throwable ignored) { }
                final Bitmap fb = bm;
                ui.post(new Runnable() { @Override public void run() {
                    synchronized (loading) { loading.remove(key); }
                    if (fb != null) { bitmaps.put(key, fb); if (onLoaded != null) onLoaded.run(); }
                } });
            } }, "reader-inline-img").start();
            return null;
        }

        void clear() { bitmaps.evictAll(); }
    }

    /** 行内图的显示大小 {宽, 高}（像素）。textPx = 正文字号，maxW / maxH = 正文区域大小。 */
    static float[] size(int[] d, float textPx, float maxW, float maxH) {
        float w, h;
        if (d == null || d[0] <= 0 || d[1] <= 0) { h = textPx * 1.2f; w = h; }
        else {
            // 按“书里的图是给 16px 字号做的”放大到现在的字号；字那么大的小图（公式、生僻字）最高不超过约两行半
            h = d[1] * textPx / 16f;
            if (d[1] <= 96) h = Math.max(textPx * 0.8f, Math.min(h, textPx * 2.6f));
            w = h * d[0] / d[1];
        }
        if (w > maxW) { h = h * maxW / w; w = maxW; }
        if (h > maxH * 0.8f) { w = w * maxH * 0.8f / h; h = maxH * 0.8f; }
        return new float[] { Math.max(1f, w), Math.max(1f, h) };
    }

    /** 文字里的一张行内图：宽高固定（创建时算好），竖直方向和这行字的中线对齐。 */
    static final class Span extends ReplacementSpan {
        final Store store; final String src; final float w, h;
        Span(Store store, String src, float w, float h) { this.store = store; this.src = src; this.w = w; this.h = h; }

        @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) {
                Paint.FontMetricsInt p = paint.getFontMetricsInt();
                float mid = (p.ascent + p.descent) / 2f;
                int top = (int) Math.floor(mid - h / 2f), bot = (int) Math.ceil(mid + h / 2f);
                fm.ascent = Math.min(p.ascent, top); fm.top = Math.min(p.top, top);
                fm.descent = Math.max(p.descent, bot); fm.bottom = Math.max(p.bottom, bot);
                fm.leading = p.leading;
            }
            return (int) Math.ceil(w);
        }

        @Override public void draw(Canvas c, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            Paint.FontMetricsInt p = paint.getFontMetricsInt();
            float mid = y + (p.ascent + p.descent) / 2f;
            RectF r = new RectF(x, mid - h / 2f, x + w, mid + h / 2f);
            Bitmap b = store == null ? null : store.bitmap(src, Math.round(w), Math.round(h));
            if (b != null) { c.drawBitmap(b, null, r, null); return; }
            Paint fr = new Paint(Paint.ANTI_ALIAS_FLAG);
            fr.setStyle(Paint.Style.STROKE); fr.setStrokeWidth(1f); fr.setColor(0xFFB0B0B0);
            c.drawRect(r, fr);
        }
    }

    /** sp[0, len) 里每个 INL 字（对应 chapter 里 base + i 的位置）挂上行内图。有图返回 true。 */
    static boolean attach(android.text.Spannable sp, String chapter, int base, Store store, float textPx, float maxW, float maxH) {
        boolean any = false;
        int n = sp.length();
        for (int i = 0; i < n; i++) {
            if (sp.charAt(i) != Epub.INL) continue;
            Epub.Img im = Epub.inlineAt(chapter, base + i);
            int[] d = im == null || store == null ? null : store.dims(chapter, im);
            float[] wh = size(d, textPx, maxW, maxH);
            sp.setSpan(new Span(store, im == null ? "" : im.src, wh[0], wh[1]), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            any = true;
        }
        return any;
    }

    /** s[from, to) 里有没有行内图占位字（只扫这一段） */
    static boolean has(String s, int from, int to) {
        for (int i = Math.max(0, from), e = Math.min(s.length(), to); i < e; i++) if (s.charAt(i) == Epub.INL) return true;
        return false;
    }
}
