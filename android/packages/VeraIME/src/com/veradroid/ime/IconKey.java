// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.TextView;

/**
 * A key whose face is a drawn line icon instead of a word (系统字体没有 ⇧ ⌫ ↵ 这些符号，画出来比写“退格”“回车”干净)。
 * The icon uses the key's current text colour, so it turns white with the rest of the key when pressed.
 * The word stays as the content description (screen readers, UI dumps).
 */
final class IconKey extends TextView {
    static final int SHIFT = 1, BACKSPACE = 2, ENTER = 3;
    /** 编辑面板（第二十轮）：方向键和行首 / 行尾画箭头，不再写“上移”“行首”两个字 */
    static final int UP = 4, DOWN = 5, LEFT = 6, RIGHT = 7, HOME = 8, END = 9;

    private final int icon;
    /** SHIFT only: 0 = off, 1 = next letter upper, 2 = caps lock */
    private int level;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float d;

    IconKey(Context c, int icon, String word) {
        super(c);
        this.icon = icon;
        d = c.getResources().getDisplayMetrics().density;
        setContentDescription(word);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    void setLevel(int l) {
        if (l == level) return;
        level = l;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float u = Math.min(getHeight() * 0.3f, 13 * d);    // icon half-size
        p.setColor(getCurrentTextColor());
        p.setStrokeWidth(Math.max(2f, 1.6f * d));
        path.reset();
        switch (icon) {
            case SHIFT: {
                // outline arrow pointing up; filled when on; a bar under it when locked
                float top = cy - u, mid = cy - u * 0.05f, bot = cy + u * 0.7f, w = u * 0.95f, s = u * 0.42f;
                if (level == 2) { top -= u * 0.2f; mid -= u * 0.2f; bot -= u * 0.2f; }
                path.moveTo(cx, top);
                path.lineTo(cx + w, mid);
                path.lineTo(cx + s, mid);
                path.lineTo(cx + s, bot);
                path.lineTo(cx - s, bot);
                path.lineTo(cx - s, mid);
                path.lineTo(cx - w, mid);
                path.close();
                p.setStyle(level > 0 ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                c.drawPath(path, p);
                if (level == 2) {
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    float y = bot + u * 0.32f;
                    c.drawRect(cx - s, y, cx + s, y + u * 0.14f, p);
                }
                break;
            }
            case BACKSPACE: {
                // a tag pointing left with an x in it
                float l = cx - u * 1.35f, r = cx + u * 1.15f, t = cy - u * 0.72f, b = cy + u * 0.72f, n = l + u * 0.62f;
                path.moveTo(l, cy);
                path.lineTo(n, t);
                path.lineTo(r, t);
                path.lineTo(r, b);
                path.lineTo(n, b);
                path.close();
                p.setStyle(Paint.Style.STROKE);
                c.drawPath(path, p);
                float x0 = (n + r) / 2f + u * 0.02f, k = u * 0.3f;
                c.drawLine(x0 - k, cy - k, x0 + k, cy + k, p);
                c.drawLine(x0 - k, cy + k, x0 + k, cy - k, p);
                break;
            }
            case ENTER: {
                // ↵ : down from the top right, then left, with an arrow head
                float r = cx + u * 1.1f, t = cy - u * 0.85f, y = cy + u * 0.35f, l = cx - u * 1.1f, h = u * 0.5f;
                p.setStyle(Paint.Style.STROKE);
                path.moveTo(r, t);
                path.lineTo(r, y);
                path.lineTo(l, y);
                c.drawPath(path, p);
                c.drawLine(l, y, l + h, y - h, p);
                c.drawLine(l, y, l + h, y + h, p);
                break;
            }
            case UP: case DOWN: case LEFT: case RIGHT: case HOME: case END: {
                // 一根直线加箭头；行首 / 行尾在箭头那头多一道竖线（⇤ ⇥）
                p.setStyle(Paint.Style.STROKE);
                float L = u * 1.05f, h = u * 0.55f;
                int dx = icon == LEFT || icon == HOME ? -1 : icon == RIGHT || icon == END ? 1 : 0;
                int dy = icon == UP ? -1 : icon == DOWN ? 1 : 0;
                float hx = cx + dx * L, hy = cy + dy * L, tx = cx - dx * L, ty = cy - dy * L;
                c.drawLine(tx, ty, hx, hy, p);
                if (dx != 0) { c.drawLine(hx, hy, hx - dx * h, hy - h, p); c.drawLine(hx, hy, hx - dx * h, hy + h, p); }
                else { c.drawLine(hx, hy, hx - h, hy - dy * h, p); c.drawLine(hx, hy, hx + h, hy - dy * h, p); }
                if (icon == HOME || icon == END) { float bx = hx + dx * u * 0.28f; c.drawLine(bx, cy - u * 0.8f, bx, cy + u * 0.8f, p); }
                break;
            }
        }
    }
}
