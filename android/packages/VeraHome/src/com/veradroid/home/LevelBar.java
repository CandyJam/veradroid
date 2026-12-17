// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** A horizontal level bar (brightness / warmth). Tap or drag anywhere on it; the value is committed when the finger lifts. */
class LevelBar extends View {
    interface Listener { void onCommit(int value); }

    private final Paint paint = new Paint();
    private int max = 24, value = 0, shown = -1;
    private Listener listener;

    LevelBar(Context c) {
        super(c);
        paint.setAntiAlias(false);
    }

    void setListener(Listener l) { listener = l; }
    void setMax(int m) { max = Math.max(1, m); invalidate(); }
    void setValue(int v) { value = Math.max(0, Math.min(max, v)); shown = -1; invalidate(); }
    int getValue() { return value; }
    int getMax() { return max; }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        int v = shown >= 0 ? shown : value;
        // 第十二轮：和方块风格的亮度条一个样子——细的圆头胶囊轨道（整条高度的一半不到），已到的部分涂黑；
        // 触摸区仍是整个控件的高度。以前是一个粗黑框方块条，在面板里最显眼、最笨重。
        float sw = Math.max(2f, getResources().getDisplayMetrics().density * 1.1f);
        float th = Math.max(sw * 4, Math.min(h * 0.42f, getResources().getDisplayMetrics().density * 9));
        float top = (h - th) / 2f, r = th / 2f;
        paint.setAntiAlias(true);
        paint.setColor(Color.BLACK);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sw);
        android.graphics.RectF rf = new android.graphics.RectF(sw / 2f, top + sw / 2f, w - sw / 2f, top + th - sw / 2f);
        c.drawRoundRect(rf, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
        float fill = (w - sw) * Math.max(0, Math.min(max, v)) / (float) Math.max(1, max);
        if (fill > 0) {
            rf.set(sw / 2f, top + sw / 2f, sw / 2f + Math.max(th - sw, fill), top + th - sw / 2f);
            c.drawRoundRect(rf, r, r, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;   // 只当进度条用（主页“继续阅读”）
        int w = Math.max(1, getWidth());
        int v = Math.round(Math.max(0f, Math.min(1f, e.getX() / w)) * max);
        switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        case MotionEvent.ACTION_MOVE:
            if (v != (shown >= 0 ? shown : value)) { shown = v; invalidate(); }
            return true;
        case MotionEvent.ACTION_UP:
            boolean dirty = value != v || shown >= 0;
            value = v; shown = -1;
            if (dirty) invalidate();
            if (listener != null) listener.onCommit(v);
            return true;
        case MotionEvent.ACTION_CANCEL:
            if (shown >= 0) { shown = -1; invalidate(); }
            return true;
        }
        return true;
    }
}
