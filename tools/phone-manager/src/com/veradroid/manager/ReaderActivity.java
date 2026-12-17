package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.veradroid.manager.core.BookText;
import com.veradroid.manager.core.Locator;
import com.veradroid.manager.core.Progress;

import java.io.File;
import java.util.Collections;

/** 简易阅读器：TXT / EPUB 的文字，分页，点左边上一页、点右边下一页、点中间出菜单；记住位置；可同步回 Kindle。 */
public class ReaderActivity extends Activity {
    private BookText book;
    private String key;
    private File file;
    private PageView page;
    private LinearLayout menu;
    private TextView menuInfo;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        file = new File(getIntent().getStringExtra("path"));
        Lib.prefs(this).edit().putLong("open:" + file.getName(), System.currentTimeMillis()).apply();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFF8F5EC);
        page = new PageView(this);
        root.addView(page);
        menu = buildMenu();
        menu.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(menu, lp);
        setContentView(root);
        page.message = "正在打开…";

        Ui.bg(this, null, new Ui.Job<Object[]>() {
            @Override Object[] run() throws Exception {
                BookText bt = BookText.load(file);
                String k = Lib.key(ReaderActivity.this, file);
                int start = Lib.pos(ReaderActivity.this, k);
                String how = null;
                if (getIntent().getBooleanExtra("fromKindle", false)) {
                    Locator.Result r = Locator.locate(bt.text, getIntent().getStringExtra("snippet"), getIntent().getDoubleExtra("percent", 0));
                    start = r.offset;
                    how = r.how;
                }
                return new Object[] { bt, k, Math.max(0, start), how };
            }
            @Override void ok(Object[] r) {
                book = (BookText) r[0];
                key = (String) r[1];
                page.message = null;
                page.setText(book.text, (Integer) r[2]);
                String how = (String) r[3];
                if (how != null) Ui.toast(ReaderActivity.this, Locator.BY_PERCENT.equals(how) ? "已按百分比跳到 Kindle 上的进度附近" : "已跳到 Kindle 上读到的地方");
            }
            @Override void fail(Activity a, Exception e) { page.message = "打不开：" + Ui.msg(e); page.invalidate(); }
        });
    }

    private LinearLayout buildMenu() {
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setBackgroundColor(0xF0FFFFFF);
        m.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 16));
        menuInfo = Ui.text(this, "", 15, Ui.INK);
        m.addView(menuInfo);
        final SeekBar sb = new SeekBar(this);
        sb.setMax(1000);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user && book != null) menuInfo.setText("跳到 " + p / 10.0 + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (book == null) return;
                int at = (int) ((long) s.getProgress() * book.text.length() / 1000);
                page.setStart(paragraphStart(at));
                updateMenu();
            }
        });
        m.addView(sb);
        m.setTag(sb);
        LinearLayout r = Ui.row(m);
        Ui.small(r, "字小", new View.OnClickListener() { @Override public void onClick(View v) { page.zoom(-2); } });
        Ui.small(r, "字大", new View.OnClickListener() { @Override public void onClick(View v) { page.zoom(2); } });
        Ui.small(r, "目录", new View.OnClickListener() { @Override public void onClick(View v) { toc(); } });
        LinearLayout r2 = Ui.row(m);
        Ui.small(r2, "同步回 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { syncBack(); } });
        Ui.small(r2, "关闭", new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        return m;
    }

    private int paragraphStart(int at) {
        if (book == null) return 0;
        at = Math.max(0, Math.min(at, book.text.length()));
        int nl = book.text.lastIndexOf('\n', Math.max(0, at - 1));
        return nl < 0 ? 0 : (at - nl < 400 ? nl + 1 : at);
    }

    private void toggleMenu() {
        if (book == null) return;
        if (menu.getVisibility() == View.VISIBLE) { menu.setVisibility(View.GONE); return; }
        updateMenu();
        menu.setVisibility(View.VISIBLE);
    }

    private void updateMenu() {
        if (book == null) return;
        double p = page.percent();
        String ch = book.chapterAt(page.start);
        menuInfo.setText(book.title + "\n" + (ch.isEmpty() ? "" : ch + " · ") + Progress.percentText(p));
        ((SeekBar) menu.getTag()).setProgress((int) (p * 1000));
    }

    private void toc() {
        if (book == null || book.chapters.isEmpty()) { Ui.toast(this, "这本书没有识别出目录"); return; }
        String[] names = new String[book.chapters.size()];
        for (int i = 0; i < names.length; i++) names[i] = book.chapters.get(i).title;
        new AlertDialog.Builder(this).setTitle("目录").setItems(names, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { page.setStart(book.chapters.get(w).offset); updateMenu(); }
        }).show();
    }

    private void savePos() {
        if (book == null || key == null) return;
        Lib.savePos(this, key, page.start, page.percent());
        Sync.saveSnippet(this, key, Locator.snippetAt(book.text, page.start), file.getName(), book.title);
    }

    private void syncBack() {
        if (book == null) return;
        savePos();
        final Store s = Conn.get();
        if (s == null) {
            Ui.alert(this, "还没连接 Kindle", "进度已经记在手机上了。连上 Kindle 后（数据线或 Wi-Fi），在首页的“阅读进度”里点“同步回 Kindle”。");
            return;
        }
        Ui.bg(this, "正在同步回 Kindle…", new Ui.Job<Integer>() {
            @Override Integer run() throws Exception { return Sync.push(ReaderActivity.this, s, Collections.singletonList(key)); }
            @Override void ok(Integer n) {
                Ui.alert(ReaderActivity.this, "已同步", "在 Kindle 上用 VeraDroid 自带的阅读器打开《" + book.title + "》，会跳到 " + Progress.percentText(page.percent()) + " 这里。"
                    + (s.cable() ? "\n（先拔线，回到 VeraDroid 再打开）" : ""));
            }
        });
    }

    @Override protected void onPause() {
        savePos();
        super.onPause();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { page.next(); return true; }
        if (code == KeyEvent.KEYCODE_VOLUME_UP) { page.prev(); return true; }
        if (code == KeyEvent.KEYCODE_BACK && menu.getVisibility() == View.VISIBLE) { menu.setVisibility(View.GONE); return true; }
        return super.onKeyDown(code, e);
    }

    /** 一页一页画：从 start 开始排一段文字，量出这一页能放到哪（end）。 */
    final class PageView extends View {
        String text = "", message;
        int start, end;
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint sp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private StaticLayout layout;
        private final int pad;
        private float downX;

        PageView(Context c) {
            super(c);
            float d = getResources().getDisplayMetrics().density;
            pad = (int) (20 * d);
            tp.setColor(0xFF1E1E1E);
            tp.setTextSize(Lib.prefs(c).getFloat("fontSp", 19f) * getResources().getDisplayMetrics().scaledDensity);
            sp.setColor(0xFF888888);
            sp.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        }

        void setText(String t, int s) { text = t; setStart(s); }

        void setStart(int s) {
            start = Math.max(0, Math.min(s, Math.max(0, text.length() - 1)));
            relayout();
            invalidate();
            savePos();
        }

        double percent() { return text.isEmpty() ? 0 : end >= text.length() ? 1.0 : (double) start / text.length(); }

        void zoom(int dsp) {
            float sd = getResources().getDisplayMetrics().scaledDensity;
            float cur = tp.getTextSize() / sd + dsp;
            cur = Math.max(12, Math.min(36, cur));
            tp.setTextSize(cur * sd);
            Lib.prefs(getContext()).edit().putFloat("fontSp", cur).apply();
            relayout();
            invalidate();
        }

        private int textW() { return getWidth() - 2 * pad; }
        private int textH() { return getHeight() - 2 * pad - (int) (sp.getTextSize() * 2); }

        private int chunk() {
            float cs = tp.getTextSize();
            int perPage = (int) ((textW() / cs + 1) * (textH() / (cs * 1.45f) + 1));
            return Math.max(1500, perPage * 2 + 200);
        }

        private StaticLayout lay(CharSequence s) {
            return new StaticLayout(s, tp, Math.max(10, textW()), Layout.Alignment.ALIGN_NORMAL, 1.45f, 0f, false);
        }

        private void relayout() {
            if (getWidth() == 0 || text.isEmpty()) return;
            int ce = Math.min(text.length(), start + chunk());
            StaticLayout sl = lay(text.subSequence(start, ce));
            int h = textH();
            int line = sl.getLineForVertical(h);
            if (sl.getLineBottom(line) > h && line > 0) line--;
            end = start + sl.getLineEnd(line);
            if (end <= start) end = Math.min(text.length(), start + 1);
            layout = lay(text.subSequence(start, end));
        }

        void next() {
            if (end >= text.length()) { Ui.toast(getContext(), "已经是最后一页"); return; }
            setStart(end);
        }

        void prev() {
            if (start <= 0) { Ui.toast(getContext(), "已经是第一页"); return; }
            int cb = Math.max(0, start - chunk());
            if (cb > 0) {
                // 从段首开始排，换行位置才和往后翻时一致
                int nl = text.indexOf('\n', cb);
                if (nl >= 0 && nl < start - 1 && nl - cb < (start - cb) / 2) cb = nl + 1;
            }
            StaticLayout sl = lay(text.subSequence(cb, start));
            int n = sl.getLineCount();
            int h = textH();
            int bottom = sl.getLineBottom(n - 1);
            int i = n - 1;
            while (i > 0 && bottom - sl.getLineTop(i - 1) <= h) i--;
            setStart(cb + sl.getLineStart(i));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { relayout(); }

        @Override protected void onDraw(Canvas c) {
            if (message != null || layout == null) {
                tp.setTextAlign(Paint.Align.LEFT);
                StaticLayout m = new StaticLayout(message == null ? "" : message, tp, Math.max(10, textW()), Layout.Alignment.ALIGN_CENTER, 1.3f, 0, false);
                c.save();
                c.translate(pad, getHeight() / 3f);
                m.draw(c);
                c.restore();
                return;
            }
            c.save();
            c.translate(pad, pad);
            c.clipRect(0, 0, textW(), textH());
            layout.draw(c);
            c.restore();
            String ch = book == null ? "" : book.chapterAt(start);
            float y = getHeight() - pad + sp.getTextSize() * 0.2f;
            sp.setTextAlign(Paint.Align.LEFT);
            String cht = ch.length() > 18 ? ch.substring(0, 18) + "…" : ch;
            c.drawText(cht, pad, y, sp);
            sp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(Progress.percentText(percent()), getWidth() - pad, y, sp);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { downX = e.getX(); return true; }
            if (e.getAction() == MotionEvent.ACTION_UP) {
                if (book == null) return true;
                float dx = e.getX() - downX;
                float w = getWidth();
                if (menu.getVisibility() == View.VISIBLE) { menu.setVisibility(View.GONE); return true; }
                if (Math.abs(dx) > w / 6) { if (dx < 0) next(); else prev(); return true; }   // 左右滑也能翻页
                float x = e.getX();
                if (x < w / 3) prev();
                else if (x > w * 2 / 3 || e.getY() > getHeight() * 0.75f) next();
                else toggleMenu();
                return true;
            }
            return true;
        }
    }
}
