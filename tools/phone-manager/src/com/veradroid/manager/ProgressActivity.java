package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.veradroid.manager.core.BookKey;
import com.veradroid.manager.core.BookText;
import com.veradroid.manager.core.Progress;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** 阅读进度：读 documents/.vdsync/progress.json，显示每本书在 Kindle 上读到哪；拉到手机接着读；把手机进度同步回 Kindle。 */
public class ProgressActivity extends Activity {
    private Progress.Doc doc;
    private String err;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        if (doc != null) render();
    }

    private void load() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在读取 Kindle 上的阅读进度…", new Ui.Job<Progress.Doc>() {
            @Override Progress.Doc run() throws Exception {
                String j = s.readProgress();
                if (j == null) return null;
                return Progress.parse(j);
            }
            @Override void ok(Progress.Doc d) { doc = d; err = d == null ? "Kindle 上还没有进度记录。用 VeraDroid 自带的阅读器读过书以后才会有（需要较新版本的 VeraDroid）。" : null; render(); }
            @Override void fail(Activity a, Exception e) { err = Ui.msg(e); render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "阅读进度", true);
        final Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。"); return; }

        final List<String> pend = Sync.pending(this);
        LinearLayout up = Ui.card(body);
        up.addView(Ui.text(this, pend.isEmpty() ? "手机上没有要同步的进度" : "手机上有 " + pend.size() + " 本书的进度还没同步回 Kindle", 16, Ui.INK));
        up.addView(Ui.text(this, "同步后，在 Kindle 上用 VeraDroid 打开这本书会自动跳到手机上读到的地方。", 14, Ui.SUB));
        if (!pend.isEmpty()) {
            LinearLayout r = Ui.row(up);
            Ui.small(r, "同步回 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { push(pend); } });
        }

        Ui.header(body, "Kindle 上的进度" + (doc != null && doc.device.length() > 0 ? "（" + doc.device + "）" : ""));
        if (err != null) Ui.para(body, err).setTextColor(Ui.WARN);
        if (doc != null) {
            if (doc.books.isEmpty()) Ui.para(body, "还没有读过的书。");
            for (final Progress.Entry e : doc.books) {
                LinearLayout c = Ui.card(body);
                TextView t = Ui.text(this, e.displayTitle(), 18, Ui.INK);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                c.addView(t);
                ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                pb.setMax(1000);
                pb.setProgress(e.percent < 0 ? 0 : (int) (Math.min(1, e.percent) * 1000));
                c.addView(pb);
                String line = "读到 " + Progress.percentText(e.percent) + (e.chapterTitle.isEmpty() ? "" : " · " + e.chapterTitle);
                c.addView(Ui.text(this, line, 15, Ui.INK));
                c.addView(Ui.text(this, Ui.time(e.ts) + (e.name.isEmpty() ? "" : " · " + e.name), 13, Ui.SUB));
                if (e.snippet.length() > 0) c.addView(Ui.text(this, "“" + e.snippet + "”", 14, Ui.SUB));
                File local = Lib.findByKey(this, e.key);
                if (local != null) {
                    long pts = Lib.ts(this, e.key);
                    String ph = pts > 0 ? "手机上读到 " + Progress.percentText(Lib.pct(this, e.key)) + "（" + Ui.time(pts) + "）" : "手机上有这本书";
                    c.addView(Ui.text(this, ph, 14, Ui.ACCENT));
                }
                LinearLayout r = Ui.row(c);
                if (BookText.supported(e.name.isEmpty() ? e.path : e.name) || local != null)
                    Ui.small(r, local != null ? "在手机上从这里接着读" : "拉到手机，从这里接着读", new View.OnClickListener() { @Override public void onClick(View v) { open(e); } });
                else c.addView(Ui.text(this, "（手机阅读器只支持 TXT 和 EPUB）", 13, Ui.SUB));
            }
        }
        LinearLayout r = Ui.row(body);
        Ui.small(r, "刷新", new View.OnClickListener() { @Override public void onClick(View v) { load(); } });
    }

    private void push(final List<String> keys) {
        final Store s = Conn.get();
        Ui.bg(this, "正在同步回 Kindle…", new Ui.Job<Integer>() {
            @Override Integer run() throws Exception { return Sync.push(ProgressActivity.this, s, keys); }
            @Override void ok(Integer n) {
                Ui.alert(ProgressActivity.this, "已同步 " + n + " 本",
                    s.cable() ? "拔线后，在 Kindle 上进入 VeraDroid，用自带阅读器打开这本书，就会跳到手机上读到的地方。" : "在 Kindle 上用 VeraDroid 自带阅读器打开这本书，就会跳到手机上读到的地方。");
                render();
            }
        });
    }

    private void open(final Progress.Entry e) {
        File local = Lib.findByKey(this, e.key);
        if (local != null) { read(local, e); return; }
        final String[] where = Progress.locateFile(e.path);
        if (where == null) { Ui.alert(this, "找不到这本书", "Kindle 上记录的位置是 " + e.path + "，没法从这里拉取。"); return; }
        final Store s = Conn.get();
        final String name = e.name.isEmpty() ? new File(e.path).getName() : e.name;
        Ui.bg(this, "正在从 Kindle 拉取…", new Ui.Job<File>() {
            @Override File run() throws Exception {
                File f = BooksActivity.fetchToPhone(ProgressActivity.this, this, s, where[0], where[1], name, e.size);
                String k = BookKey.of(f);
                if (!k.equals(e.key)) throw new IOException("拉到的书和 Kindle 记录的不是同一个文件（可能书被替换过），已保存到手机书架，但没法按进度定位。");
                return f;
            }
            @Override void ok(File f) { read(f, e); }
        });
    }

    private void read(File f, Progress.Entry e) {
        Intent i = new Intent(this, ReaderActivity.class).putExtra("path", f.getPath());
        long phoneTs = 0;
        try { phoneTs = Lib.ts(this, Lib.key(this, f)); } catch (IOException ignored) { }
        if (e.ts > phoneTs) i.putExtra("snippet", e.snippet).putExtra("percent", e.percent).putExtra("fromKindle", true);
        else Ui.toast(this, "手机上读得更新，从手机上的位置打开");
        startActivity(i);
    }
}
