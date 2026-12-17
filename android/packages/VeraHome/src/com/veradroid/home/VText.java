package com.veradroid.home;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * 阅读器的竖排（群反馈 12-11：“一键竖排”）。从右往左一列一列排，每列从上往下：
 *  - 汉字直立，一个字一格（格高 = 字号），列宽 = 字号 × 行距；
 *  - 句读（，。、．）画在格子右上角；
 *  - 括号、引号、破折号、省略号、波浪号和西文字母 / 数字横躺（顺时针转 90°），引号先换成直角引号「」『』；
 *  - 换行开新的一列，段首按“首行缩进”空几格。
 * 分页（fit）和绘制（draw）走同一段排版代码，一页放多少字和画出来的完全一致。
 */
final class VText {
    private VText() { }

    private static final int UP = 0, ROT = 1, SHIFT = 2;

    interface Sink { void put(char ch, int kind, float cx, float y, float adv); }
    /** 还要知道每个字在原文里的下标（点字 / 画高亮用）：run 在交出每个字之前先调 at(k) */
    interface IndexedSink extends Sink { void at(int k); }

    static char map(char c) {
        switch (c) {
        case '“': return '「';   // “ -> 「
        case '”': return '」';   // ” -> 」
        case '‘': return '『';   // ‘ -> 『
        case '’': return '』';   // ’ -> 』
        default: return c;
        }
    }

    static int kind(char c) {
        if (c == '，' || c == '。' || c == '、' || c == '．' || c == '﹐' || c == '﹒') return SHIFT;
        if (c >= 0x21 && c <= 0x7E) return ROT;
        switch (c) {
        case '「': case '」': case '『': case '』': case '（': case '）': case '《': case '》': case '〈': case '〉':
        case '【': case '】': case '〔': case '〕': case '［': case '］': case '｛': case '｝': case '〖': case '〗':
        case '—': case '―': case '…': case '～': case '－': case '﹏': case '–': case '·':
            return ROT;
        default:
            return UP;
        }
    }

    /**
     * 从 s[i] 排到 lim（不含）：w × h 的区域里放得下的最后一个字之后的位置。sink 不为 null 时顺便把每个字的位置交给它。
     * paraStart：i 是不是一段的开头（要缩进）。
     */
    static int run(CharSequence s, int i, int lim, Paint p, float w, float h, float ls, int indent, boolean paraStart, Sink sink) {
        float px = p.getTextSize();
        float colW = Math.max(px, px * ls);
        int cols = Math.max(1, (int) (w / colW));
        final float side = Math.max(0f, (w - cols * colW) / 2f);   // 放不满一列的余量两边平分，左右边距一样（#285）
        h = Math.max(px, h - px * 0.7f);   // 给挂在列尾的标点留出位置，不压到页脚
        int col = 0;
        float y = 0;
        boolean para = paraStart;
        int k = i;
        for (; k < lim; k++) {
            char c = s.charAt(k);
            if (c == '\r' || c == Epub.INL) continue;   // 行内图的占位字：竖排不画图，也不画成方框
            if (c == '\n') {
                if (y > 0) { col++; y = 0; if (col >= cols) return k + 1; }
                para = true;
                continue;
            }
            if (para) {
                para = false;
                if (indent > 0) {
                    // 原文自带的全角空格缩进不再叠加
                    while (k < lim && (s.charAt(k) == '　' || s.charAt(k) == ' ')) k++;
                    if (k >= lim) break;
                    c = s.charAt(k);
                    if (c == '\n' || c == '\r') { k--; continue; }
                    y += indent * px;
                }
            }
            if (c == ' ' && y == 0) continue;
            char d = map(c);
            int kd = kind(d);
            float adv = c == ' ' ? px * 0.5f : kd == ROT && d < 0x80 ? p.measureText(String.valueOf(d)) : px;
            // 避头：句读、问叹号、闭括号 / 引号不放在一列开头，挂在上一列末尾（压进下边距，最多一个字）
            if (y + adv > h && y > 0 && !(noStart(d) && y <= h)) {
                col++; y = 0;
                if (col >= cols) return k;
            }
            if (sink != null && c != ' ') {
                float cx = w - side - colW * col - colW / 2f;
                if (sink instanceof IndexedSink) ((IndexedSink) sink).at(k);
                sink.put(d, kd, cx, y, adv);
            }
            y += adv;
        }
        return lim;
    }

    static boolean noStart(char c) {
        return "，。、．？！；：」』）》〉】〕］｝〗…—～,.?!;:)]}".indexOf(c) >= 0;
    }

    /** 一页放得下的文字到哪里为止（不画）。 */
    static int fit(CharSequence s, int i, int lim, Paint p, float w, float h, float ls, int indent) {
        boolean ps = i == 0 || s.charAt(i - 1) == '\n';
        int e = run(s, i, lim, p, w, h, ls, indent, ps, null);
        return e <= i ? Math.min(lim, i + 1) : e;
    }

    /** 竖排里 (x, y)（相对排版区域左上角）底下的字的下标；离最近的字超过一个字宽算没点中，返回 -1。 */
    static int offsetAt(CharSequence s, Paint p, float w, float h, float ls, int indent, boolean paraStart, final float x, final float y) {
        final float px = p.getTextSize();
        final float colW = Math.max(px, px * ls);
        final int[] best = { -1 }; final float[] bd = { Float.MAX_VALUE }; final int[] cur = { 0 };
        run(s, 0, s.length(), p, w, h, ls, indent, paraStart, new IndexedSink() {
            @Override public void at(int k) { cur[0] = k; }
            @Override public void put(char ch, int kd, float cx, float cy, float adv) {
                float dx = Math.abs(x - cx), dy = y < cy ? cy - y : y > cy + adv ? y - cy - adv : 0;
                if (dx > colW / 2f && dy > 0) dx += colW;   // 同一列里优先
                float d = dx * dx + dy * dy;
                if (d < bd[0]) { bd[0] = d; best[0] = cur[0]; }
            }
        });
        return bd[0] <= colW * colW * 1.5f ? best[0] : -1;
    }

    /** 竖排的划线 / 高亮：[a, b) 里每个字的格子交给 box（列中心 cx、上沿 y、高 adv、列宽 colW）。 */
    interface Box { void box(int k, float cx, float y, float adv, float colW); }
    static void boxes(CharSequence s, Paint p, float w, float h, float ls, int indent, boolean paraStart, final int a, final int b, final Box box) {
        final float colW = Math.max(p.getTextSize(), p.getTextSize() * ls);
        final int[] cur = { 0 };
        run(s, 0, Math.min(s.length(), b), p, w, h, ls, indent, paraStart, new IndexedSink() {
            @Override public void at(int k) { cur[0] = k; }
            @Override public void put(char ch, int kd, float cx, float y, float adv) { if (cur[0] >= a && cur[0] < b) box.box(cur[0], cx, y, adv, colW); }
        });
    }

    /** 画在 (left, top) 起的 w × h 里。 */
    static void draw(final Canvas cv, CharSequence s, final Paint p, final float left, final float top, float w, float h, float ls, int indent, boolean paraStart) {
        final float px = p.getTextSize();
        final float mid = -(p.ascent() + p.descent()) / 2f;          // 字形竖直居中时基线离格子中线多远
        final char[] one = new char[1];
        run(s, 0, s.length(), p, w, h, ls, indent, paraStart, new Sink() {
            @Override public void put(char ch, int kd, float cx, float y, float adv) {
                one[0] = ch;
                float tw = p.measureText(one, 0, 1);
                float x = left + cx, cy = top + y + adv / 2f;
                if (kd == ROT) {
                    cv.save();
                    cv.rotate(90, x, cy);
                    cv.drawText(one, 0, 1, x - tw / 2f, cy + mid, p);
                    cv.restore();
                } else if (kd == SHIFT) {
                    cv.drawText(one, 0, 1, x - tw / 2f + px * 0.5f, cy + mid - px * 0.5f, p);
                } else {
                    cv.drawText(one, 0, 1, x - tw / 2f, cy + mid, p);
                }
            }
        });
    }
}
