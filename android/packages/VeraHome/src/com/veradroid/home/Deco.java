package com.veradroid.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.Calendar;
import java.util.Locale;

/**
 * 装饰：桌面（经典 / 方块）和读书票共用的“印刷品”风格。
 *   - 字体：借 Kindle 自带的（/data/media/0/KindleFonts）：英文衬线 Baskerville / Bookerly，中文宋体 STSong；没有就退回系统字体
 *   - MastheadView：首页刊头（报纸报头：大号日期、星期、农历、每日一句、连续阅读印章）
 *   - TodayStub：今日小票（今天读了多久、几页、连续天数、在读的书；锯齿票边、条形码），点开是阅读日票
 * 墨水屏：只用黑、深灰、浅灰、白；整块静态画，没有动画。
 */
final class Deco {
    private Deco() { }

    static Typeface font(Typeface fallback, String... names) {
        if (LaunchGuard.safe) return fallback;   // 安全模式：不借 Kindle 的字体文件
        for (String n : names) {
            java.io.File f = new java.io.File("/data/media/0/KindleFonts", n);
            if (f.isFile()) try { return Typeface.createFromFile(f); } catch (Throwable ignored) { }
        }
        return fallback;
    }
    private static Typeface display, serif, serifB, song, songB;
    /** 画占位封面时取字体用（Fonts.serif 要 Context；Application 级，不会泄漏 Activity）。 */
    static volatile Context sCtx;
    static synchronized Typeface display() { if (display == null) display = font(Typeface.create(Typeface.SERIF, Typeface.BOLD), "Baskerville-Bold.ttf", "BookerlyDisplay-Bold.ttf", "Bookerly-Bold.ttf", "Palatino-Bold.ttf"); return display; }
    static synchronized Typeface serif() { if (serif == null) serif = font(Typeface.create(Typeface.SERIF, Typeface.NORMAL), "Bookerly-Regular.ttf", "Baskerville-Regular.ttf", "Palatino-Regular.ttf"); return serif; }
    static synchronized Typeface serifBold() { if (serifB == null) serifB = font(Typeface.create(Typeface.SERIF, Typeface.BOLD), "Bookerly-Bold.ttf", "Baskerville-Bold.ttf", "Palatino-Bold.ttf"); return serifB; }
    static synchronized Typeface song() { if (song == null) song = font(Typeface.DEFAULT, "STSongMedium.ttf", "STSongTC.ttf"); return song; }
    static synchronized Typeface songBold() { if (songB == null) songB = font(Typeface.DEFAULT_BOLD, "STSongBold.ttf", "STSongMedium.ttf"); return songB; }

    // 小字 / 点线以前用 60 灰（墨水屏上抖成网点、发虚），统一成纯黑；封面图案里的浅灰纹理保留
    static final int INK = Color.BLACK, DARK = Color.BLACK, MID = Color.rgb(120, 120, 120), LIGHT = Color.rgb(205, 205, 205);

    static void dots(Canvas cv, Paint p, float x0, float x1, float y, float r, float gap) {
        p.setStyle(Paint.Style.FILL); p.setColor(DARK); p.setPathEffect(null);
        for (float x = x0; x <= x1; x += gap) cv.drawCircle(x, y, r, p);
    }
    /** 报纸式双线：上粗下细。 */
    static void doubleRule(Canvas cv, Paint p, float x0, float x1, float y, float thick) {
        p.setStyle(Paint.Style.FILL); p.setColor(INK); p.setPathEffect(null);
        cv.drawRect(x0, y, x1, y + thick, p);
        cv.drawRect(x0, y + thick * 2.2f, x1, y + thick * 2.6f, p);
    }
    /** 小菱形花饰 ◆，两边短线：—— ◆ —— */
    static void fleuron(Canvas cv, Paint p, float cx, float cy, float s, float arm) {
        p.setStyle(Paint.Style.FILL); p.setColor(INK); p.setPathEffect(null);
        Path d = new Path();
        d.moveTo(cx, cy - s); d.lineTo(cx + s, cy); d.lineTo(cx, cy + s); d.lineTo(cx - s, cy); d.close();
        cv.drawPath(d, p);
        p.setStrokeWidth(Math.max(1, s / 3)); p.setStyle(Paint.Style.STROKE);
        cv.drawLine(cx - s * 2 - arm, cy, cx - s * 2, cy, p);
        cv.drawLine(cx + s * 2, cy, cx + s * 2 + arm, cy, p);
    }

    private static final String[] CN_DOW = { "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六" };
    private static final String[] EN_DOW = { "SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY" };
    private static final String[] EN_MON = { "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC" };
    private static final String[] CN_MON = { "一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月" };

    /**
     * 首页刊头：
     *   ════════════════════════ (双线)
     *   11 │ DEC · 十二月 2026        “每日一句……”        (连续)
     *      │ 星期五 · FRIDAY            —— 作者《题》       ( 9 天)
     *      │ 冬月十二
     *   ··························································
     */
    static class MastheadView extends View {
        /** 首页卡片单独的大小（FB-315），建卡片时从 Ui.cardScale 取一次。 */
        private final float sc = Ui.cardScale;
        private float dd() { return getResources().getDisplayMetrics().density * sc; }
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private String[] poem;
        private int streak;
        private String lunar = "";
        MastheadView(final Context c) {
            super(c);
            try { poem = BlocksCards.poemOfDay(c); } catch (Throwable ignored) { }
            try { streak = Journal.streak(c); } catch (Throwable ignored) { }
            try {   // 农历 + 节气：“农历冬月十二 · 大雪”
                Calendar n = Calendar.getInstance();
                int y = n.get(Calendar.YEAR), m = n.get(Calendar.MONTH) + 1, dd = n.get(Calendar.DAY_OF_MONTH);
                String[] l = Lunar.lunar(y, m, dd);
                String term = Lunar.term(y, m, dd);
                if (l != null) lunar = Lunar.label(l) + (term != null ? " · " + Lunar.termShow(term) : "");
            } catch (Throwable ignored) { }
            setClickable(true);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                Intent it = new Intent(c, JournalActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                c.startActivity(it);
            } });
        }
        /**
         * 第九轮：报头改成“今日书摘”——日期挪到首页顶上的问候语里，这里只留一句书摘：
         * 左上一个大号引号，宋体 / Bookerly 的引文，右下一行出处。不画框、不画线，靠留白。
         */
        private android.text.StaticLayout quote(int w) {
            if (poem == null) return null;
            String line = poem[2] + (poem[3] != null && poem[3].length() > 0 ? "\n" + poem[3] : "");
            float d = dd();
            tp.setTypeface(Fonts.serif(getContext())); tp.setColor(INK); tp.setTextSize(d * 17); tp.setFakeBoldText(false);
            int tw = (int) Math.max(d * 80, w - d * 34);
            return new android.text.StaticLayout(line, tp, tw, android.text.Layout.Alignment.ALIGN_NORMAL, 1.3f, 0, false);
        }
        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            float d = dd();
            android.text.StaticLayout l = quote(w);
            int lines = l == null ? 0 : Math.min(4, l.getLineCount());
            int qh = l == null ? 0 : l.getLineBottom(lines - 1);
            setMeasuredDimension(w, l == null ? 0 : (int) (d * 18 + qh + d * 22));
        }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), d = dd();
            android.text.StaticLayout l = quote((int) w);
            if (l == null) return;
            tp.setTypeface(serifBold()); tp.setColor(INK); tp.setTextSize(d * 44);
            cv.drawText("\u201C", 0, d * 42, tp);
            int lines = Math.min(4, l.getLineCount());
            tp.setTypeface(Fonts.serif(getContext())); tp.setTextSize(d * 17);
            cv.save(); cv.translate(d * 34, d * 18); cv.clipRect(0, 0, w, l.getLineBottom(lines - 1)); l.draw(cv); cv.restore();
            tp.setTypeface(Fonts.typeface(getContext())); tp.setTextSize(d * 13); tp.setTextAlign(Paint.Align.RIGHT);
            String by = "—— " + poem[1] + (poem[0] != null && poem[0].length() > 0 ? "《" + poem[0] + "》" : "");
            while (by.length() > 6 && tp.measureText(by) > w - d * 34) by = by.substring(0, by.length() - 2) + "…";
            cv.drawText(by, w, d * 18 + l.getLineBottom(lines - 1) + d * 17, tp);
            tp.setTextAlign(Paint.Align.LEFT);
        }
    }

    /**
     * 今日小票：一条横的小票（左右锯齿），左边“今日 TODAY”大字和日期，中间三格（今天读了多久 / 翻了几页 / 连续几天），
     * 右边在读的书和进度，底下细条形码。点它打开阅读日票。
     */
    static class TodayStub extends View {
        /** 首页卡片单独的大小（FB-315），建卡片时从 Ui.cardScale 取一次。 */
        private final float sc = Ui.cardScale;
        private float dd() { return getResources().getDisplayMetrics().density * sc; }
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private TicketArt.Day day;
        TodayStub(final Context c) {
            super(c);
            try { day = TicketArt.dayData(c); } catch (Throwable ignored) { }
            setClickable(true);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                c.startActivity(new Intent(c, JournalActivity.class).putExtra("art", 1).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } });
        }
        /**
         * 第九轮：不再是锯齿票据（英文小字、条形码、撕口），改成一条素净的“今天”：
         * 三个数字（Bookerly）+ 名字，细竖线隔开；宽的屏幕右边再放“本周”（第二十九轮起，以前是“在读”的书名）。上下各一条细线。
         */
        @Override protected void onMeasure(int ws, int hs) { setMeasuredDimension(MeasureSpec.getSize(ws), (int) (dd() * 96)); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), d = dd();
            if (day == null) return;
            float hl = Math.max(1, Math.round(d * 0.6f));
            p.setStyle(Paint.Style.FILL); p.setColor(INK); p.setPathEffect(null);
            cv.drawRect(0, 0, w, hl, p);
            cv.drawRect(0, h - hl, w, h, p);
            int streak = 0;
            try { streak = Journal.streak(getContext()); } catch (Throwable ignored) { }
            String[][] cells = { { TicketArt.shortMin(day.todayMin), L.t("今天读了") }, { String.valueOf(day.todayPages), L.t("翻页") }, { String.valueOf(streak), L.t("连续天数") } };
            boolean wide = w > d * 380;
            float colW = (wide ? w * 0.62f : w) / 3f;
            for (int i = 0; i < 3; i++) {
                float x = i * colW + (i == 0 ? 0 : d * 16);
                tp.setTypeface(Fonts.serif(getContext())); tp.setColor(INK); tp.setTextSize(d * 30); tp.setFakeBoldText(false);
                cv.drawText(cells[i][0], x, d * 50, tp);
                tp.setTypeface(Fonts.typeface(getContext())); tp.setTextSize(d * 13);
                cv.drawText(cells[i][1], x, d * 74, tp);
                if (i > 0) cv.drawRect(i * colW, d * 22, i * colW + hl, h - d * 22, p);
            }
            if (wide) {
                float rx = w * 0.62f + d * 16, rw = w - rx;
                cv.drawRect(w * 0.62f, d * 22, w * 0.62f + hl, h - d * 22, p);
                tp.setTypeface(Fonts.typeface(getContext())); tp.setTextSize(d * 13);
                // 第二十九轮：右边不再写“在读 某书”（和上面“继续阅读”重复），改成“本周”：一共读了多久 + 最近 7 天七个小方块，
                // 读满一天（≥ MIN_DAY_MIN 分钟）涂黑、没读满空心，今天那格下面一道短线（Kobo 的“人话数字”，不画图表）
                int[] wk = new int[7]; int sum = 0;
                long now = System.currentTimeMillis();
                for (int k = 0; k < 7; k++) {
                    try { wk[k] = Journal.minutes(getContext(), Journal.day(now - (6 - k) * 86400000L)); } catch (Throwable ignored) { }
                    sum += wk[k];
                }
                cv.drawText(L.t("本周"), rx, d * 32, tp);
                tp.setTypeface(Fonts.serif(getContext())); tp.setTextSize(d * 20);
                cv.drawText(TicketArt.shortMin(sum), rx, d * 56, tp);
                float sq = Math.round(Math.min(d * 12, (rw - d * 6 * 6) / 7f)), gap = sq > 0 ? (rw - sq * 7) / 6f : 0;   // 整数像素：墨水屏上小数坐标的边会被抗锯齿摊成灰点
                gap = Math.min(gap, d * 8);
                float sy = Math.round(d * 66), sw = Math.max(2f, Math.round(d));
                for (int k = 0; k < 7; k++) {
                    float sx = Math.round(rx + k * (sq + gap));
                    if (wk[k] >= Journal.MIN_DAY_MIN) { p.setStyle(Paint.Style.FILL); cv.drawRect(sx, sy, sx + sq, sy + sq, p); }
                    else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(sw); cv.drawRect(sx + sw / 2, sy + sw / 2, sx + sq - sw / 2, sy + sq - sw / 2, p); }
                    if (k == 6) { p.setStyle(Paint.Style.FILL); cv.drawRect(sx, sy + sq + d * 3, sx + sq, sy + sq + d * 3 + sw, p); }
                }
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    // ------------------------------------------------------------------ 占位封面

    /**
     * 没有封面图的书：按书名哈希挑一种版式，画成一本书的样子（墨水屏灰度）。
     * 0 双线框 + 宋体竖排感的大字；1 顶部深色书名条；2 左侧书脊 + 斜纹头；3 中间圆章。
     */
    static void cover(Canvas c, Paint p, android.text.TextPaint tp, Lib.Book b, int w, int h) {
        String title = b.title == null ? "" : b.title;
        int style = (title.hashCode() & 0x7fffffff) % 4;
        float u = Math.min(w, h) / 100f;
        c.drawColor(Color.WHITE);
        if (LaunchGuard.safe || u <= 0) { plainCover(c, p, tp, title, b.ext(), w, h); return; }
        p.setPathEffect(null);
        String ext = b.ext().toUpperCase(Locale.US);
        String author = b.author == null ? "" : b.author;
        // 第十一轮：占位封面改成“书系设计封面”——上半部按书名生成一幅纯黑白几何图案（同心圆、斜条、点阵、色块、日出、棋盘），
        // 下半部白底：宋体 / Bookerly 书名、作者、右下格式。同一本书每次都一样，一排书各不相同，又是同一套书系的样子。
        int h2 = title.hashCode() & 0x7fffffff;
        int pat = h2 % 6;
        float m = u * 6;                      // 外边距
        float pb = h * 0.56f;                 // 图案区底边
        p.setStyle(Paint.Style.FILL); p.setColor(INK);
        c.save();
        c.clipRect(m, m, w - m, pb);
        float L = m, T = m, R = w - m, B = pb, W = R - L, H = B - T, cx = (L + R) / 2f, cy = (T + B) / 2f;
        float lw = Math.max(1.5f, u * 1.4f);
        switch (pat) {
        case 0: {   // 同心圆，偏到一角
            float ox = L + W * (0.25f + ((h2 >> 4) % 3) * 0.25f), oy = B;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(lw * 1.6f);
            for (float r = u * 6; r < W * 1.4f; r += u * 7) c.drawCircle(ox, oy, r, p);
            break; }
        case 1: {   // 斜条纹，粗细交替
            p.setStyle(Paint.Style.STROKE);
            int k = 0;
            for (float x = L - H; x < R + H; x += u * 8, k++) { p.setStrokeWidth(k % 3 == 0 ? u * 4 : lw); c.drawLine(x, B, x + H, T, p); }
            break; }
        case 2: {   // 点阵，越往下点越大
            int cols = 7; float gap = W / cols;
            for (int i = 0; i < cols; i++) for (float y = T + gap / 2; y < B; y += gap) {
                float rr = gap * 0.12f + gap * 0.30f * (y - T) / H;
                c.drawCircle(L + gap * (i + 0.5f), y, rr, p);
            }
            break; }
        case 3: {   // 瑞士风长短横块
            float bh = H / 9f;
            for (int i = 0; i < 9; i += 2) {
                float len = W * (0.35f + (((h2 >> (i + 2)) & 7) / 7f) * 0.6f);
                if (((h2 >> i) & 1) == 0) c.drawRect(L, T + i * bh, L + len, T + (i + 1) * bh, p);
                else c.drawRect(R - len, T + i * bh, R, T + (i + 1) * bh, p);
            }
            break; }
        case 4: {   // 日出：一轮实心半圆 + 下面水平线
            float r = W * 0.30f, hy = T + H * 0.62f;
            c.drawCircle(cx, hy, r, p);
            c.drawRect(L, hy, R, B, p);
            p.setColor(Color.WHITE);
            for (float y = hy + u * 3; y < B; y += u * 5) c.drawRect(L, y, R, y + Math.max(1f, u * 1.2f), p);
            p.setColor(INK);
            break; }
        default: {  // 黑白三角棋盘
            float sz = W / 4f;
            for (int i = 0; i < 4; i++) for (int j = 0; j * sz < H; j++) {
                float x0 = L + i * sz, y0 = T + j * sz;
                Path tr = new Path();
                if (((i + j + h2) & 1) == 0) { tr.moveTo(x0, y0); tr.lineTo(x0 + sz, y0); tr.lineTo(x0, y0 + sz); }
                else { tr.moveTo(x0 + sz, y0); tr.lineTo(x0 + sz, y0 + sz); tr.lineTo(x0, y0 + sz); }
                tr.close(); c.drawPath(tr, p);
            }
            break; }
        }
        c.restore();
        p.setStyle(Paint.Style.FILL); p.setColor(INK);
        c.drawRect(m, pb, w - m, pb + Math.max(1f, u * 0.8f), p);   // 图案下沿一道线
        // 书名
        tp.setTypeface(Fonts.serif(sCtx)); tp.setFakeBoldText(false); tp.setColor(INK);
        float ts = Math.max(u * 8, Math.min(u * 12, w / Math.max(4f, Math.min(8f, title.length() * 0.9f))));
        tp.setTextSize(ts);
        int tw = (int) (w - m * 2 - u * 2);
        android.text.StaticLayout tl = new android.text.StaticLayout(title, tp, Math.max(1, tw), android.text.Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
        float ty = pb + u * 6;
        float room = h - u * 16 - ty;
        int lines = tl.getLineCount();
        while (lines > 1 && tl.getLineBottom(lines - 1) > room) lines--;
        c.save(); c.translate(m + u, ty); c.clipRect(0, 0, tw, tl.getLineBottom(lines - 1)); tl.draw(c); c.restore();
        tp.setTypeface(Fonts.typeface(sCtx)); tp.setTextSize(u * 5.5f);
        String au = author;
        while (au.length() > 1 && tp.measureText(au) > w * 0.6f) au = au.substring(0, au.length() - 2) + "…";
        if (au.length() > 0) c.drawText(au, m + u, h - u * 8, tp);
        tp.setTextAlign(Paint.Align.RIGHT); tp.setLetterSpacing(0.12f);
        c.drawText(ext, w - m - u, h - u * 8, tp);
        tp.setLetterSpacing(0); tp.setTextAlign(Paint.Align.LEFT);
    }
    /** 安全模式的书封：白底细框，书名居中，格式名在下（2.0.88 以前的画法）。 */
    private static void plainCover(Canvas c, Paint p, android.text.TextPaint tp, String title, String ext, int w, int h) {
        p.setStyle(Paint.Style.STROKE); p.setColor(INK); p.setStrokeWidth(Math.max(1, w / 80f));
        c.drawRect(1, 1, w - 1, h - 1, p);
        tp.setTypeface(Typeface.DEFAULT_BOLD); tp.setFakeBoldText(false); tp.setColor(INK);
        float ts = Math.max(12f, w / 8.5f);
        tp.setTextSize(ts);
        int pad = Math.max(6, w / 12), lw = Math.max(10, w - 2 * pad);
        android.text.StaticLayout l = new android.text.StaticLayout(title, tp, lw, android.text.Layout.Alignment.ALIGN_CENTER, 1.1f, 0, false);
        int lines = Math.min(l.getLineCount(), h > w ? 4 : 2);
        int th = lines > 0 ? l.getLineBottom(lines - 1) : 0;
        c.save(); c.translate(pad, Math.max(4, (h - th) / 2 - h / 14)); c.clipRect(0, 0, lw, th); l.draw(c); c.restore();
        tp.setTextSize(ts * 0.62f); tp.setTextAlign(Paint.Align.CENTER);
        c.drawText(ext == null ? "" : ext.toUpperCase(Locale.US), w / 2f, h - ts * 0.7f, tp);
        tp.setTextAlign(Paint.Align.LEFT);
    }
    private static void titleBlock(Canvas c, android.text.TextPaint tp, String s, float x, float y, float w, float hMax, float u, int color) {
        tp.setTypeface(songBold()); tp.setFakeBoldText(true); tp.setColor(color);
        float size = u * 13;
        android.text.StaticLayout l;
        for (int guard = 0; ; guard++) {
            tp.setTextSize(size);
            l = new android.text.StaticLayout(s, tp, (int) Math.max(10, w), android.text.Layout.Alignment.ALIGN_CENTER, 1.1f, 0, false);
            if (l.getHeight() <= hMax || size < u * 6 || guard >= 12 || u <= 0) break;
            size -= u;
        }
        int lines = l.getLineCount();
        while (lines > 1 && l.getLineBottom(lines - 1) > hMax) lines--;
        float th = l.getLineBottom(lines - 1);
        c.save(); c.translate(x, y + (hMax - th) / 2); c.clipRect(0, 0, w, th); l.draw(c); c.restore();
        tp.setFakeBoldText(false);
    }
    private static void small(Canvas c, android.text.TextPaint tp, String s, float cx, float y, float u, int color) {
        tp.setTypeface(serifBold()); tp.setColor(color); tp.setTextSize(u * 6.5f); tp.setTextAlign(Paint.Align.CENTER);
        String t = s;
        while (t.length() > 2 && tp.measureText(t) > u * 86) t = t.substring(0, t.length() - 2) + "…";
        c.drawText(t, cx, y, tp);
        tp.setTextAlign(Paint.Align.LEFT);
    }
}
