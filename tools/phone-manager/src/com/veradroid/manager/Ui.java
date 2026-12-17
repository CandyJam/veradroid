package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 界面小工具：所有界面都用代码搭，字大、按钮大、少用术语。 */
final class Ui {
    static final int INK = 0xFF222222, SUB = 0xFF666666, BG = 0xFFF6F4EF, CARD = 0xFFFFFFFF, ACCENT = 0xFF2B5D8C, OK = 0xFF2E7D32, WARN = 0xFFB26A00, ERR = 0xFFC62828, LINE = 0xFFDDDDDD;
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Ui() { }

    static int dp(Context c, float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()); }

    /** 整页：顶栏（返回 + 标题）+ 可滚动的竖排内容，返回内容容器。 */
    static LinearLayout page(final Activity a, String title, boolean back) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(ACCENT);
        bar.setPadding(dp(a, 8), dp(a, 12), dp(a, 16), dp(a, 12));
        if (back) {
            TextView b = new TextView(a);
            b.setText("‹ 返回");
            b.setTextColor(Color.WHITE);
            b.setTextSize(17);
            b.setPadding(dp(a, 8), dp(a, 4), dp(a, 16), dp(a, 4));
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { a.finish(); } });
            bar.addView(b);
        } else {
            bar.setPadding(dp(a, 20), dp(a, 14), dp(a, 16), dp(a, 14));
        }
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bar);
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        a.setContentView(root);
        return body;
    }

    static GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }

    static TextView text(Context c, String s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView header(LinearLayout parent, String s) {
        Context c = parent.getContext();
        TextView t = text(c, s, 15, SUB);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(c, 4), dp(c, 16), 0, dp(c, 6));
        parent.addView(t);
        return t;
    }

    static TextView para(LinearLayout parent, String s) {
        Context c = parent.getContext();
        TextView t = text(c, s, 16, INK);
        t.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        parent.addView(t);
        return t;
    }

    /** 白底圆角卡片，里面竖排。 */
    static LinearLayout card(LinearLayout parent) {
        Context c = parent.getContext();
        LinearLayout k = new LinearLayout(c);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setBackground(round(CARD, dp(c, 12), LINE));
        k.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 6);
        lp.bottomMargin = dp(c, 6);
        parent.addView(k, lp);
        return k;
    }

    /** 大按钮：粗体主标题 + 灰色说明。 */
    static LinearLayout bigButton(LinearLayout parent, String title, String sub, View.OnClickListener l) {
        Context c = parent.getContext();
        LinearLayout k = new LinearLayout(c);
        k.setOrientation(LinearLayout.VERTICAL);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[] { android.R.attr.state_pressed }, round(0xFFE8EEF5, dp(c, 12), ACCENT));
        sl.addState(new int[] {}, round(CARD, dp(c, 12), LINE));
        k.setBackground(sl);
        k.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        k.setClickable(true);
        k.setOnClickListener(l);
        TextView t = text(c, title, 19, INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        k.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = text(c, sub, 14, SUB);
            s.setPadding(0, dp(c, 4), 0, 0);
            k.addView(s);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 6);
        lp.bottomMargin = dp(c, 6);
        parent.addView(k, lp);
        return k;
    }

    /** 实心主按钮。 */
    static Button primary(LinearLayout parent, String title, View.OnClickListener l) {
        Context c = parent.getContext();
        Button b = new Button(c);
        b.setText(title);
        b.setTextSize(18);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[] { -android.R.attr.state_enabled }, round(0xFF9AAABB, dp(c, 10), 0));
        sl.addState(new int[] { android.R.attr.state_pressed }, round(0xFF1E4466, dp(c, 10), 0));
        sl.addState(new int[] {}, round(ACCENT, dp(c, 10), 0));
        b.setBackground(sl);
        b.setPadding(dp(c, 12), dp(c, 14), dp(c, 12), dp(c, 14));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        parent.addView(b, lp);
        return b;
    }

    static Button small(LinearLayout row, String title, View.OnClickListener l) {
        Context c = row.getContext();
        Button b = new Button(c);
        b.setText(title);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTextColor(ACCENT);
        b.setBackground(round(CARD, dp(c, 8), ACCENT));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(c, 8);
        lp.topMargin = dp(c, 6);
        row.addView(b, lp);
        return b;
    }

    static LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(parent.getContext());
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r);
        return r;
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }

    static void alert(Activity a, String title, String msg) {
        if (a.isFinishing()) return;
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("知道了", null).show();
    }

    static void confirm(Activity a, String title, String msg, String yes, final Runnable r) {
        if (a.isFinishing()) return;
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg).setNegativeButton("取消", null)
            .setPositiveButton(yes, new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { r.run(); } }).show();
    }

    /** 写入 / 删除前的确认：先列出要动的文件（最多显示 200 行） */
    static void confirmFiles(Activity a, String title, String intro, java.util.List<String> lines, String yes, Runnable r) {
        StringBuilder b = new StringBuilder();
        if (intro != null && intro.length() > 0) b.append(intro).append("\n\n");
        int n = 0;
        for (String l : lines) {
            if (n++ >= 200) { b.append("…… 还有 ").append(lines.size() - 200).append(" 个\n"); break; }
            b.append("· ").append(l).append('\n');
        }
        confirm(a, title, b.toString().trim(), yes, r);
    }

    static android.widget.CheckBox check(LinearLayout parent, String label, boolean on) {
        Context c = parent.getContext();
        android.widget.CheckBox cb = new android.widget.CheckBox(c);
        cb.setText(label);
        cb.setTextSize(16);
        cb.setTextColor(INK);
        cb.setChecked(on);
        cb.setPadding(dp(c, 4), dp(c, 6), 0, dp(c, 6));
        parent.addView(cb);
        return cb;
    }

    /** 首页的功能格子：一行两个，粗体标题 + 一行灰字。items 依次是 标题、说明、点击。 */
    static void tiles(LinearLayout parent, Object... items) {
        Context c = parent.getContext();
        LinearLayout row = null;
        for (int i = 0; i < items.length; i += 3) {
            if ((i / 3) % 2 == 0) {
                row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                parent.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            LinearLayout k = new LinearLayout(c);
            k.setOrientation(LinearLayout.VERTICAL);
            StateListDrawable sl = new StateListDrawable();
            sl.addState(new int[] { android.R.attr.state_pressed }, round(0xFFE8EEF5, dp(c, 12), ACCENT));
            sl.addState(new int[] {}, round(CARD, dp(c, 12), LINE));
            k.setBackground(sl);
            k.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
            k.setClickable(true);
            k.setOnClickListener((View.OnClickListener) items[i + 2]);
            TextView t = text(c, (String) items[i], 17, INK);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            k.addView(t);
            TextView s = text(c, (String) items[i + 1], 13, SUB);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            k.addView(s);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins(dp(c, 3), dp(c, 4), dp(c, 3), dp(c, 4));
            row.addView(k, lp);
        }
        if (row != null && row.getChildCount() == 1) {
            View pad = new View(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
            lp.setMargins(dp(c, 3), 0, dp(c, 3), 0);
            row.addView(pad, lp);
        }
    }

    /** 列表里的一行：勾选框 + 两行文字 */
    static android.widget.CheckBox checkRow(LinearLayout parent, String title, String sub, boolean on) {
        Context c = parent.getContext();
        LinearLayout k = card(parent);
        k.setPadding(dp(c, 10), dp(c, 8), dp(c, 12), dp(c, 8));
        k.setOrientation(LinearLayout.HORIZONTAL);
        k.setGravity(Gravity.CENTER_VERTICAL);
        final android.widget.CheckBox cb = new android.widget.CheckBox(c);
        cb.setChecked(on);
        k.addView(cb);
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(text(c, title, 16, INK));
        if (sub != null && sub.length() > 0) tx.addView(text(c, sub, 13, SUB));
        k.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        k.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { cb.toggle(); } });
        return cb;
    }

    /** 带进度条的等待框（后台线程里用 Prog.set 更新） */
    static final class Prog implements com.veradroid.manager.core.KindleApi.Progress {
        final ProgressDialog pd;
        private int last = -1;
        Prog(Activity a, String msg) {
            pd = new ProgressDialog(a);
            pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
            pd.setMax(100);
            pd.setCancelable(false);
            pd.setMessage(msg);
            pd.show();
        }
        void msg(final String m) { MAIN.post(new Runnable() { @Override public void run() { pd.setMessage(m); pd.setProgress(0); } }); last = -1; }
        @Override public void update(long done, long total) {
            final int p = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
            if (p == last) return;
            last = p;
            MAIN.post(new Runnable() { @Override public void run() { pd.setProgress(p); } });
        }
        void close() { MAIN.post(new Runnable() { @Override public void run() { try { pd.dismiss(); } catch (Exception ignored) { } } }); }
    }

    /** 带进度条的后台任务：run 返回给用户看的结果（null = 只弹个提示“完成”），结束后调 after（可为 null） */
    abstract static class PJob { abstract String run(Prog p) throws Exception; }

    static void ptask(final Activity a, String msg, final PJob j, final Runnable after) {
        final Prog p = new Prog(a, msg);
        new Thread(new Runnable() {
            @Override public void run() {
                String r = null;
                Exception err = null;
                try { r = j.run(p); } catch (Exception e) { err = e; } catch (Throwable t) { err = new Exception("出错了：" + t); }
                final String fr = r;
                final Exception fe = err;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        try { p.pd.dismiss(); } catch (Exception ignored) { }
                        if (a.isFinishing()) return;
                        if (fe != null) alert(a, "没成功", msg(fe));
                        else if (fr == null) toast(a, "完成");
                        else alert(a, "完成", fr);
                        if (after != null) after.run();
                    }
                });
            }
        }, "ptask").start();
    }

    static String size(long b) {
        if (b < 0) return "未知";
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.0f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }

    static String time(long ms) {
        if (ms <= 0) return "";
        long d = System.currentTimeMillis() - ms;
        if (d >= 0 && d < 60000) return "刚刚";
        if (d >= 0 && d < 3600000) return (d / 60000) + " 分钟前";
        if (d >= 0 && d < 86400000) return (d / 3600000) + " 小时前";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    /** 后台任务：可选的等待框，结束后回主线程。 */
    abstract static class Job<T> {
        abstract T run() throws Exception;
        void ok(T t) { }
        void fail(Activity a, Exception e) { alert(a, "没成功", msg(e)); }
        private ProgressDialog pd;
        /** 后台线程里调：更新等待框文字 */
        void say(final String s) {
            MAIN.post(new Runnable() { @Override public void run() { if (pd != null) pd.setMessage(s); } });
        }
    }

    static String msg(Exception e) {
        String m = e.getMessage();
        if (e instanceof java.net.SocketTimeoutException) return "连接超时：Kindle 没有回应。请确认 Kindle 没有休眠、传书服务还开着。";
        if (e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException) return "连不上 Kindle：请确认手机和 Kindle 连的是同一个 Wi-Fi，并且 Kindle 上的传书服务开着。";
        if (e instanceof java.net.UnknownHostException) return "没有网络，或者连不上官网。请检查手机网络。";
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    static <T> void bg(final Activity a, String wait, final Job<T> j) {
        if (wait != null) {
            j.pd = new ProgressDialog(a);
            j.pd.setMessage(wait);
            j.pd.setCancelable(false);
            j.pd.show();
        }
        new Thread(new Runnable() {
            @Override public void run() {
                T r = null;
                Exception err = null;
                try { r = j.run(); } catch (Exception e) { err = e; } catch (Throwable t) { err = new Exception("出错了：" + t); }
                final T fr = r;
                final Exception fe = err;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (j.pd != null) try { j.pd.dismiss(); } catch (Exception ignored) { }
                        if (a.isFinishing()) return;
                        if (fe != null) j.fail(a, fe); else j.ok(fr);
                    }
                });
            }
        }, "job").start();
    }
}
