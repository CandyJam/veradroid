package com.veradroid.manager;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.BookText;
import com.veradroid.manager.core.KindleApi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 传书：把手机里的书放进 Kindle 的 documents；列出、删除 Kindle 上的书；把书拉到手机上读。 */
public class BooksActivity extends Activity {
    private static final int REQ_PICK = 11;
    private List<Store.Item> items = new ArrayList<Store.Item>();
    private boolean loaded;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在读取 Kindle 上的书…", new Ui.Job<List<Store.Item>>() {
            @Override List<Store.Item> run() throws Exception {
                List<Store.Item> r = s.list();
                Collections.sort(r, new Comparator<Store.Item>() { @Override public int compare(Store.Item a, Store.Item b) { return Long.compare(b.time, a.time); } });
                return r;
            }
            @Override void ok(List<Store.Item> r) { items = r; loaded = true; render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "传书", true);
        final Store s = Conn.get();
        if (s == null) {
            Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。");
            return;
        }
        Ui.para(body, "连接：" + s.label()).setTextColor(Ui.SUB);
        Ui.primary(body, "从手机选书放进 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { pick(); } });
        Ui.para(body, "支持 EPUB、TXT、MOBI、AZW3、PDF 等。书会放进 Kindle 的书库（documents）"
            + (s.cable() ? "，拔线后在 Kindle 书库就能看到。" : "，VeraDroid 的书库和 Kindle 原生书库都能看到。")).setTextColor(Ui.SUB);

        Ui.header(body, loaded ? "Kindle 上的书（" + items.size() + "）" : "Kindle 上的书");
        if (loaded && items.isEmpty()) Ui.para(body, "一本也没有。");
        for (final Store.Item it : items) {
            LinearLayout c = Ui.card(body);
            TextView t = Ui.text(this, it.name, 17, Ui.INK);
            c.addView(t);
            c.addView(Ui.text(this, Ui.size(it.size) + (it.time > 0 ? " · " + Ui.time(it.time) : "") + (s.cable() ? "" : " · " + it.whereText()), 14, Ui.SUB));
            LinearLayout r = Ui.row(c);
            if (BookText.supported(it.name))
                Ui.small(r, "拉到手机读", new View.OnClickListener() { @Override public void onClick(View v) { pull(it); } });
            boolean script = it.name.toLowerCase().endsWith(".sh");
            if (!script || s.cable())
                Ui.small(r, "删除", new View.OnClickListener() { @Override public void onClick(View v) { del(it); } });
        }
        LinearLayout r = Ui.row(body);
        Ui.small(r, "刷新列表", new View.OnClickListener() { @Override public void onClick(View v) { load(); } });
    }

    private void del(final Store.Item it) {
        String extra = it.name.toLowerCase().endsWith(".sh") ? "\n\n注意：这是 VeraDroid 的书库入口脚本，删了以后 Kindle 书库里就没有这个入口了。" : "";
        Ui.confirm(this, "删除这本书？", it.name + "\n\n从 Kindle 上删除后不能恢复。" + extra, "删除", new Runnable() {
            @Override public void run() {
                final Store s = Conn.get();
                Ui.bg(BooksActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { s.delete(it); return null; }
                    @Override void ok(Void v) { Ui.toast(BooksActivity.this, "已删除"); load(); }
                });
            }
        });
    }

    private void pull(final Store.Item it) {
        final Store s = Conn.get();
        final String root = "books".equals(it.where) ? "sdcard" : "kindle";
        final String rel = "books".equals(it.where) ? "Books/" + it.name : it.name;
        Ui.bg(this, "正在从 Kindle 拉取…", new Ui.Job<File>() {
            @Override File run() throws Exception { return fetchToPhone(BooksActivity.this, this, s, root, rel, it.name, it.size); }
            @Override void ok(File f) { startActivity(new Intent(BooksActivity.this, ReaderActivity.class).putExtra("path", f.getPath())); }
        });
    }

    /** 从 Kindle 拉一本书放进手机书架（同名同大小的就直接用已有的）。 */
    static File fetchToPhone(android.content.Context c, final Ui.Job<?> job, Store s, String root, String rel, String name, final long size) throws IOException {
        File exist = new File(Lib.dir(c), name);
        if (exist.isFile() && size > 0 && exist.length() == size) return exist;
        File dst = Lib.target(c, name);
        File part = new File(dst.getPath() + ".part");
        boolean ok = false;
        try {
            s.fetch(root, rel, new FileOutputStream(part), new KindleApi.Progress() {
                long last;
                @Override public void update(long done, long total) {
                    long now = System.currentTimeMillis();
                    if (job != null && now - last > 300) { last = now; long t = total > 0 ? total : size; job.say("正在从 Kindle 拉取… " + (t > 0 ? done * 100 / t + "%" : Ui.size(done))); }
                }
            });
            if (!part.renameTo(dst)) throw new IOException("保存失败");
            ok = true;
            return dst;
        } finally {
            if (!ok) part.delete();
        }
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_PICK); }
        catch (Exception e) { Ui.alert(this, "打不开文件选择", "这台手机没有系统的文件选择器。"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        final List<Uri> us = new ArrayList<Uri>();
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) us.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) us.add(data.getData());
        if (us.isEmpty()) return;
        send(us);
    }

    private void send(final List<Uri> us) {
        final Store s = Conn.get();
        if (s == null) { Ui.alert(this, "没连接", "请先连接 Kindle。"); return; }
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.setMessage("准备中…");
        pd.show();
        new Thread(new Runnable() {
            @Override public void run() {
                final StringBuilder report = new StringBuilder();
                int ok = 0;
                for (int i = 0; i < us.size(); i++) {
                    Uri u = us.get(i);
                    String[] ns = Lib.nameSize(BooksActivity.this, u);
                    final String name = ns[0];
                    long size = Long.parseLong(ns[1]);
                    final String head = (us.size() > 1 ? "（" + (i + 1) + "/" + us.size() + "）" : "") + name;
                    Ui.MAIN.post(new Runnable() { @Override public void run() { pd.setMessage("正在放进 Kindle：" + head); pd.setProgress(0); } });
                    try {
                        if (name.toLowerCase().endsWith(".sh") && !s.cable()) throw new IOException("Wi-Fi 不能传脚本文件");
                        if (size < 0) size = measure(u);
                        InputStream in = getContentResolver().openInputStream(u);
                        if (in == null) throw new IOException("读不了这个文件");
                        try {
                            s.put(name, in, size, false, new KindleApi.Progress() {
                                int lastPct = -1;
                                @Override public void update(long done, long total) {
                                    final int pct = total > 0 ? (int) (done * 100 / total) : 0;
                                    if (pct != lastPct) { lastPct = pct; Ui.MAIN.post(new Runnable() { @Override public void run() { pd.setProgress(pct); } }); }
                                }
                            });
                        } finally {
                            try { in.close(); } catch (Exception ignored) { }
                        }
                        ok++;
                    } catch (Exception e) {
                        report.append("失败：").append(name).append("：").append(Ui.msg(e)).append('\n');
                    }
                }
                final int fok = ok;
                Ui.MAIN.post(new Runnable() {
                    @Override public void run() {
                        try { pd.dismiss(); } catch (Exception ignored) { }
                        if (isFinishing()) return;
                        if (report.length() == 0) Ui.toast(BooksActivity.this, "已放进 Kindle：" + fok + " 个文件");
                        else Ui.alert(BooksActivity.this, "放进 Kindle：成功 " + fok + " 个", report.toString());
                        load();
                    }
                });
            }
        }, "send").start();
    }

    private long measure(Uri u) throws IOException {
        InputStream in = getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("读不了这个文件");
        try {
            byte[] b = new byte[65536];
            long n = 0;
            int k;
            while ((k = in.read(b)) > 0) n += k;
            return n;
        } finally {
            in.close();
        }
    }
}
