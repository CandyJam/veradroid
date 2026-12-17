package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;

import java.util.ArrayList;
import java.util.List;

/** 字体：veradroid/fonts（VeraDroid 的 /sdcard/Fonts，应用里选字体用）和 fonts/（Kindle 原生阅读器）；添加 TTF / OTF / TTC、删除。 */
public class FontsActivity extends Activity {
    private static final int REQ_FONT = 41;
    private static final String[] DIRS = { KPaths.VD_FONTS, KPaths.K_FONTS };
    private static final String[] DIR_NAMES = { "给 VeraDroid 应用用（veradroid/fonts）", "给 Kindle 原生阅读器用（fonts）" };
    private List<KFile> fonts;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Fs fs = FsUtil.fs();
        if (fs == null || !fs.fullRoot()) return;
        Ui.bg(this, "正在读取字体…", new Ui.Job<List<KFile>>() {
            @Override List<KFile> run() throws Exception {
                List<KFile> r = new ArrayList<KFile>();
                for (String d : DIRS) {
                    List<KFile> ls = fs.ls(d);
                    if (ls != null) for (KFile f : ls) if (!f.folder && KPaths.isFont(f.name)) r.add(f);
                }
                return r;
            }
            @Override void ok(List<KFile> r) { fonts = r; render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "字体", true);
        Store s = Conn.get();
        if (s instanceof WifiStore) {
            Ui.para(body, "Wi-Fi 连接时只能给 VeraDroid 应用加字体（Kindle 会放进 VeraDroid 的 Fonts 文件夹，在 VeraDroid 设置 › 显示 里选）。要看已有字体、删除或者给 Kindle 原生阅读器加字体，请用数据线连接。");
            Ui.primary(body, "选字体文件（TTF / OTF / TTC）", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(FontsActivity.this, REQ_FONT, "*/*", true); } });
            return;
        }
        Fs fs = FsUtil.need(this, body, null);
        if (fs == null) return;
        if (!fs.fullRoot()) { Ui.para(body, "字体文件夹在 Kindle 根目录，你当时只选了 documents 看不到。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层。"); return; }
        Ui.para(body, "VeraDroid 的字体在应用里（如微信读书、VeraDroid 设置 › 显示）选用；Kindle 原生阅读器的字体要越狱后才认，在 Kindle 看书时的 Aa › 字体 里选。").setTextColor(Ui.SUB);
        Ui.primary(body, "添加字体", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(FontsActivity.this, REQ_FONT, "*/*", true); } });
        for (int i = 0; i < DIRS.length; i++) {
            Ui.header(body, DIR_NAMES[i]);
            int n = 0;
            if (fonts != null) for (final KFile f : fonts) {
                if (!KPaths.parent(f.path).equals(DIRS[i])) continue;
                n++;
                LinearLayout k = Ui.card(body);
                k.addView(Ui.text(this, f.name, 16, Ui.INK));
                k.addView(Ui.text(this, Ui.size(f.size), 13, Ui.SUB));
                LinearLayout r = Ui.row(k);
                Ui.small(r, "删除", new View.OnClickListener() { @Override public void onClick(View v) { delete(f); } });
            }
            if (fonts != null && n == 0) Ui.para(body, "没有。").setTextColor(Ui.SUB);
        }
    }

    private void delete(final KFile f) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        List<String> l = new ArrayList<String>();
        l.add(f.path);
        Ui.confirmFiles(this, "删除这个字体？", "删了不能恢复：", l, "删除", new Runnable() {
            @Override public void run() {
                Ui.bg(FontsActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { fs.remove(f.path); return null; }
                    @Override void ok(Void v) { Ui.toast(FontsActivity.this, "已删除"); load(); }
                });
            }
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FONT || res != RESULT_OK) return;
        final List<Uri> us = new ArrayList<Uri>();
        final List<String> names = new ArrayList<String>();
        String skipped = "";
        for (Uri u : Downloads.uris(data)) {
            String n = Lib.nameSize(this, u)[0];
            if (KPaths.isFont(n)) { us.add(u); names.add(KPaths.safeName(n, "font." + KPaths.ext(n))); }
            else skipped += n + "\n";
        }
        if (!skipped.isEmpty()) Ui.toast(this, "不是字体文件，跳过了：" + skipped.trim());
        if (us.isEmpty()) return;
        if (Conn.get() instanceof WifiStore) { confirm(us, names, null); return; }
        new AlertDialog.Builder(this).setTitle("字体给谁用？").setItems(DIR_NAMES, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { confirm(us, names, DIRS[w]); }
        }).show();
    }

    private void confirm(final List<Uri> us, final List<String> names, final String dir) {
        List<String> lines = new ArrayList<String>();
        for (String n : names) lines.add(dir == null ? n : KPaths.join(dir, n));
        Ui.confirmFiles(this, "放进 Kindle？", dir == null ? "经 Wi-Fi 放进 VeraDroid 的字体文件夹：" : "要写这些文件（同名的会被替换）：", lines, "放进去", new Runnable() {
            @Override public void run() {
                final Store s = Conn.get();
                Ui.ptask(FontsActivity.this, "正在放进 Kindle…", new Ui.PJob() {
                    @Override String run(Ui.Prog p) throws Exception {
                        for (int i = 0; i < us.size(); i++) {
                            p.msg("正在放进 Kindle（" + (i + 1) + "/" + us.size() + "）" + names.get(i));
                            long len = Downloads.size(FontsActivity.this, us.get(i));
                            java.io.InputStream in = Downloads.open(FontsActivity.this, us.get(i));
                            try {
                                if (s instanceof WifiStore) ((WifiStore) s).api.upload("books", names.get(i), in, len, p);
                                else if (s instanceof Fs) ((Fs) s).write(KPaths.join(dir, names.get(i)), in, len, p);
                                else throw new java.io.IOException("连接断了");
                            } finally { try { in.close(); } catch (Exception ignored) { } }
                        }
                        return "已放进 " + us.size() + " 个字体。" + (KPaths.K_FONTS.equals(dir) ? "Kindle 原生阅读器要重启 Kindle 后才看得到新字体。" : "下次打开 VeraDroid 就能在应用里选。");
                    }
                }, new Runnable() { @Override public void run() { load(); } });
            }
        });
    }
}
