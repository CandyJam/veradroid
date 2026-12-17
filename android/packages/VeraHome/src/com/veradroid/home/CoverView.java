// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * 一本书的封面格子，整个只是一个 View：封面图（居中裁切）或者“书名 + 格式”的白底占位，外面一圈 1 像素黑框，
 * 右上角黑底白字的进度角标。以前一格是 FrameLayout + ImageView + 两三个 TextView，一页几十个控件要量要排；
 * 现在一格一个，搭一页和画一页都快，也没有按下状态（墨水屏上按下高亮是多出来的一帧）。
 */
class CoverView extends View {
    private final Lib.Book book;
    private Bitmap bitmap;
    private final boolean badge;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private StaticLayout titleLayout;
    private int titleFor = -1;

    CoverView(Context c, Lib.Book b, Bitmap bm, boolean badge) {
        super(c);
        if (Deco.sCtx == null) Deco.sCtx = c.getApplicationContext();
        book = b;
        bitmap = bm;
        this.badge = badge;
        text.setTypeface(Fonts.typeface(c));
    }

    Lib.Book book() { return book; }
    boolean hasBitmap() { return bitmap != null && !bitmap.isRecycled(); }
    void setBitmap(Bitmap bm) { if (bm != bitmap) { bitmap = bm; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // 方块风格是圆角框：封面也按圆角裁掉四个角，边框画成圆角（#271：方角封面盖住了外框的圆角）
        boolean round = Blocks.on(getContext()) && !(getParent() instanceof Blocks.RoundBox);
        float rad = round ? Math.min(Blocks.radius(getContext()), Math.min(w, h) / 6f) : 0;
        int saved = -1;
        if (round) {
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(new android.graphics.RectF(0, 0, w, h), rad, rad, android.graphics.Path.Direction.CW);
            saved = c.save(); c.clipPath(clip);
        }
        if (hasBitmap()) {
            // 居中裁切到格子的比例
            int bw = bitmap.getWidth(), bh = bitmap.getHeight();
            Rect src;
            if ((long) bw * h > (long) bh * w) { int cw = (int) ((long) bh * w / h); src = new Rect((bw - cw) / 2, 0, (bw + cw) / 2, bh); }
            else { int ch = (int) ((long) bw * h / w); src = new Rect(0, (bh - ch) / 2, bw, (bh + ch) / 2); }
            c.drawBitmap(bitmap, src, new Rect(0, 0, w, h), paint);
        } else {
            // 没有封面图：画成一本书（Deco.cover：按书名挑四种版式之一）
            Deco.cover(c, paint, text, book, w, h);
            paint.setPathEffect(null);
            text.setTypeface(Fonts.typeface(getContext()));
            text.setColor(Color.BLACK);
            text.setTextAlign(Paint.Align.LEFT);
        }
        // 第十三轮：外面已经套了 RoundBox（它自己画一圈细框、按圆角裁）就不再画第二道框——以前一本书两圈线，看着像双线框
        if (!(getParent() instanceof Blocks.RoundBox)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(Color.BLACK);
            paint.setStrokeWidth(hasBitmap() ? 1 : 2);
            float half = hasBitmap() ? 0.5f : 1f;
            if (round) c.drawRoundRect(new android.graphics.RectF(half, half, w - half, h - half), rad, rad, paint);
            else c.drawRect(half, half, w - half, h - half, paint);
        }
        if (badge && (book.percent > 0 || book.lastRead > 1)) {
            String s = book.percent >= 100 ? "已读" : book.percent + "%";
            float bs = Math.max(20f, w / 11f);   // 小封面上也要看得清
            text.setTextSize(bs);
            text.setFakeBoldText(true);
            float tw = text.measureText(s), px = bs * 0.45f, bh = bs * 1.45f;
            paint.setStyle(Paint.Style.FILL);
            c.drawRect(w - tw - 2 * px, 0, w, bh, paint);
            text.setColor(Color.WHITE);
            c.drawText(s, w - tw - px, bh - bs * 0.38f, text);
            text.setColor(Color.BLACK);
        }
        paint.setStyle(Paint.Style.FILL);
        if (saved >= 0) c.restoreToCount(saved);
    }
}
