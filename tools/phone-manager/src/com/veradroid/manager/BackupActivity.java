package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;

import com.veradroid.manager.core.BackupManifest;
import com.veradroid.manager.core.KFile;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** 备份与恢复：勾选几类文件打包成 zip 存到手机下载目录（带 manifest.json）；恢复时读 zip、勾选、同名的问跳过还是覆盖。 */
public class BackupActivity extends Activity {
    private static final int REQ_ZIP = 21;
    private final CheckBox[] boxes = new CheckBox[BackupManifest.CATS.length];
    private final boolean[] chosen = { false, true, true, true, true, true, true };
    private Runnable afterPermission;

    // 恢复
    private Uri zipUri;
    private String zipName = "";
    private List<BackupManifest.Entry> zipFiles;
    private String zipDevice = "";
    private final Set<String> restoreCats = new HashSet<String>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
    }

    private void render() {
        LinearLayout body = Ui.page(this, "备份与恢复", true);
        final Fs fs = FsUtil.need(this, body, null);
        if (fs == null) return;
        if (zipFiles != null) { renderRestore(body); return; }

        Ui.header(body, "备份到手机");
        Ui.para(body, "勾选要备份的，打包成一个 zip 存到手机的“下载 / VeraDroid”文件夹。只读 Kindle，不改 Kindle 上的东西。").setTextColor(Ui.SUB);
        LinearLayout card = Ui.card(body);
        for (int i = 0; i < BackupManifest.CATS.length; i++) {
            final int k = i;
            String label = BackupManifest.CAT_NAMES[i] + (i == 0 ? "（可能很大）" : "");
            boxes[i] = Ui.check(card, label, chosen[i]);
            boxes[i].setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { chosen[k] = on; }
            });
        }
        if (!fs.fullRoot()) Ui.para(body, "你当时只选了 documents 文件夹：VeraDroid 设置备份、屏保、字体在 Kindle 根目录下，这次备份不到。").setTextColor(Ui.WARN);
        Ui.primary(body, "开始备份", new View.OnClickListener() { @Override public void onClick(View v) { withPermission(new Runnable() { @Override public void run() { scan(fs); } }); } });

        Ui.header(body, "从备份恢复");
        Ui.para(body, "选一个以前用本应用备份的 zip，看里面有什么，勾选后写回 Kindle。").setTextColor(Ui.SUB);
        LinearLayout r = Ui.row(body);
        Ui.small(r, "选择备份文件", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(BackupActivity.this, REQ_ZIP, "application/zip", false); } });
    }

    private void withPermission(Runnable r) {
        if (Downloads.needPermission(this)) { afterPermission = r; Downloads.askPermission(this); }
        else r.run();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req != Downloads.REQ_PERM) return;
        Runnable r = afterPermission;
        afterPermission = null;
        if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED && r != null) r.run();
        else Ui.alert(this, "没有存储权限", "要存到手机的下载目录需要“存储”权限。可以到手机设置里给 VeraDroid 管家打开。");
    }

    // ------------------------------------------------------------------ 备份
    private void scan(final Fs fs) {
        final List<String> cats = new ArrayList<String>();
        for (int i = 0; i < chosen.length; i++) if (chosen[i]) cats.add(BackupManifest.CATS[i]);
        if (cats.isEmpty()) { Ui.toast(this, "至少勾一项"); return; }
        Ui.bg(this, "正在看 Kindle 上有哪些文件…", new Ui.Job<List<BackupManifest.Entry>>() {
            @Override List<BackupManifest.Entry> run() throws Exception {
                List<BackupManifest.Entry> r = new ArrayList<BackupManifest.Entry>();
                Set<String> seen = new HashSet<String>();
                for (final String cat : cats) {
                    for (String root : BackupManifest.roots(cat)) {
                        KFile top;
                        try { top = fs.stat(root); } catch (IOException e) { continue; }   // 只选了 documents 时根目录下的看不到
                        if (top == null) continue;
                        List<KFile> fsl = new ArrayList<KFile>();
                        if (top.folder) FsUtil.walk(fs, root, new FsUtil.Filter() { @Override public boolean want(KFile f) { return BackupManifest.wants(cat, f.path, f.folder); } }, fsl, 100000);
                        else if (BackupManifest.wants(cat, top.path, false)) fsl.add(top);
                        for (KFile f : fsl) if (seen.add(f.path.toLowerCase())) r.add(new BackupManifest.Entry(f.path, f.size, cat));
                    }
                }
                return r;
            }
            @Override void ok(List<BackupManifest.Entry> files) { confirmBackup(fs, cats, files); }
        });
    }

    private void confirmBackup(final Fs fs, final List<String> cats, final List<BackupManifest.Entry> files) {
        if (files.isEmpty()) { Ui.alert(this, "没东西可备份", "勾选的几类在 Kindle 上都没找到文件。"); return; }
        long[][] t = BackupManifest.totals(files);
        long total = 0;
        List<String> lines = new ArrayList<String>();
        for (int i = 0; i < BackupManifest.CATS.length; i++) {
            if (!cats.contains(BackupManifest.CATS[i])) continue;
            lines.add(BackupManifest.CAT_NAMES[i] + "：" + t[i][0] + " 个，" + Ui.size(t[i][1]));
            total += t[i][1];
        }
        final String name = BackupManifest.zipName(System.currentTimeMillis());
        Ui.confirmFiles(this, "备份这些？", "共 " + files.size() + " 个文件，" + Ui.size(total) + "。会存成手机下载目录里的 " + name + "（请确认手机空间够）。", lines, "开始备份", new Runnable() {
            @Override public void run() { doBackup(fs, cats, files, name); }
        });
    }

    private void doBackup(final Fs fs, final List<String> cats, final List<BackupManifest.Entry> files, final String name) {
        final Store s = Conn.get();
        Ui.ptask(this, "正在备份…", new Ui.PJob() {
            @Override String run(Ui.Prog p) throws Exception {
                Downloads.Target t = Downloads.create(BackupActivity.this, name, "application/zip");
                boolean ok = false;
                try {
                    ZipOutputStream z = new ZipOutputStream(t.out);
                    z.putNextEntry(new ZipEntry(BackupManifest.NAME));
                    z.write(BackupManifest.write(files, cats, s == null ? "" : s.label(), System.currentTimeMillis()).getBytes("UTF-8"));
                    z.closeEntry();
                    OutputStream keep = new FilterOutputStream(z) {
                        @Override public void write(byte[] b, int o, int n) throws IOException { out.write(b, o, n); }
                        @Override public void close() { }
                    };
                    int i = 0;
                    for (BackupManifest.Entry e : files) {
                        i++;
                        p.msg("正在备份（" + i + "/" + files.size() + "）" + e.path);
                        z.putNextEntry(new ZipEntry(e.path));
                        fs.read(e.path, keep, p);
                        z.closeEntry();
                    }
                    z.finish();
                    z.flush();
                    ok = true;
                } finally {
                    t.finish(ok);
                }
                return "已备份 " + files.size() + " 个文件，存在" + t.where + "。";
            }
        }, null);
    }

    // ------------------------------------------------------------------ 恢复
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ZIP || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        Ui.bg(this, "正在读备份…", new Ui.Job<List<BackupManifest.Entry>>() {
            String dev = "";
            @Override List<BackupManifest.Entry> run() throws Exception {
                ZipInputStream z = new ZipInputStream(Downloads.open(BackupActivity.this, u));
                List<BackupManifest.Entry> fromZip = new ArrayList<BackupManifest.Entry>();
                BackupManifest.Parsed man = null;
                try {
                    ZipEntry e;
                    byte[] buf = new byte[65536];
                    while ((e = z.getNextEntry()) != null) {
                        if (e.isDirectory()) continue;
                        if (e.getName().equals(BackupManifest.NAME)) {
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            int k;
                            while ((k = z.read(buf)) > 0) { bo.write(buf, 0, k); if (bo.size() > 16 * 1024 * 1024) throw new IOException("manifest.json 大得不正常"); }
                            man = BackupManifest.parse(new String(bo.toByteArray(), "UTF-8"));
                            continue;
                        }
                        long n = 0;
                        int k;
                        while ((k = z.read(buf)) > 0) n += k;   // 流式的 zip 条目里不一定有大小，数一遍
                        String cat = BackupManifest.catOf(e.getName());
                        if (cat != null) fromZip.add(new BackupManifest.Entry(e.getName(), n, cat));
                    }
                } finally { z.close(); }
                if (man == null) throw new IOException("这个 zip 里没有 manifest.json，不是 VeraDroid 管家做的备份");
                dev = man.device;
                // 以 zip 里真有的为准（manifest 里有、zip 里没有的不算）
                Set<String> listed = new HashSet<String>();
                for (BackupManifest.Entry e : man.files) listed.add(e.path);
                List<BackupManifest.Entry> r = new ArrayList<BackupManifest.Entry>();
                for (BackupManifest.Entry e : fromZip) if (listed.contains(e.path)) r.add(e);
                return r;
            }
            @Override void ok(List<BackupManifest.Entry> r) {
                if (r.isEmpty()) { Ui.alert(BackupActivity.this, "备份是空的", "这个备份里没有能恢复的文件。"); return; }
                zipUri = u;
                zipName = Lib.nameSize(BackupActivity.this, u)[0];
                zipFiles = r;
                zipDevice = dev;
                restoreCats.clear();
                for (BackupManifest.Entry e : r) restoreCats.add(e.cat);
                render();
            }
        });
    }

    private void renderRestore(LinearLayout body) {
        Ui.header(body, "恢复：" + zipName);
        if (!zipDevice.isEmpty()) Ui.para(body, "备份时连的是：" + zipDevice).setTextColor(Ui.SUB);
        long[][] t = BackupManifest.totals(zipFiles);
        for (int i = 0; i < BackupManifest.CATS.length; i++) {
            if (t[i][0] == 0) continue;
            final String cat = BackupManifest.CATS[i];
            CheckBox cb = Ui.checkRow(body, BackupManifest.CAT_NAMES[i], t[i][0] + " 个文件，" + Ui.size(t[i][1]), restoreCats.contains(cat));
            cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { if (on) restoreCats.add(cat); else restoreCats.remove(cat); }
            });
        }
        Ui.primary(body, "恢复勾选的", new View.OnClickListener() { @Override public void onClick(View v) { checkConflicts(); } });
        LinearLayout r = Ui.row(body);
        Ui.small(r, "换一个备份", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(BackupActivity.this, REQ_ZIP, "application/zip", false); } });
        Ui.small(r, "返回备份", new View.OnClickListener() { @Override public void onClick(View v) { zipFiles = null; render(); } });
    }

    private void checkConflicts() {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        final List<BackupManifest.Entry> sel = new ArrayList<BackupManifest.Entry>();
        for (BackupManifest.Entry e : zipFiles) if (restoreCats.contains(e.cat)) sel.add(e);
        if (sel.isEmpty()) { Ui.toast(this, "至少勾一项"); return; }
        Ui.bg(this, "正在看 Kindle 上有没有同名文件…", new Ui.Job<Set<String>>() {
            @Override Set<String> run() throws Exception {
                Map<String, Set<String>> dirs = new HashMap<String, Set<String>>();
                Set<String> clash = new HashSet<String>();
                for (BackupManifest.Entry e : sel) {
                    String d = com.veradroid.manager.core.KPaths.parent(e.path);
                    Set<String> names = dirs.get(d);
                    if (names == null) {
                        names = new HashSet<String>();
                        List<KFile> ls = null;
                        try { ls = fs.ls(d); } catch (IOException ex) { throw new IOException("写不了 " + d + "：" + ex.getMessage()); }
                        if (ls != null) for (KFile f : ls) names.add(f.name.toLowerCase());
                        dirs.put(d, names);
                    }
                    if (names.contains(e.path.substring(e.path.lastIndexOf('/') + 1).toLowerCase())) clash.add(e.path);
                }
                return clash;
            }
            @Override void ok(final Set<String> clash) {
                if (clash.isEmpty()) { confirmRestore(sel, clash, false); return; }
                new AlertDialog.Builder(BackupActivity.this).setTitle("有 " + clash.size() + " 个同名文件")
                    .setMessage("Kindle 上已经有同名的文件了（比如 " + clash.iterator().next() + "）。怎么办？")
                    .setNegativeButton("取消", null)
                    .setNeutralButton("全部覆盖", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { confirmRestore(sel, clash, true); } })
                    .setPositiveButton("跳过同名的", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { confirmRestore(sel, clash, false); } })
                    .show();
            }
        });
    }

    private void confirmRestore(List<BackupManifest.Entry> sel, Set<String> clash, boolean overwrite) {
        final Set<String> todo = new HashSet<String>();
        List<String> lines = new ArrayList<String>();
        long total = 0;
        for (BackupManifest.Entry e : sel) {
            boolean c = clash.contains(e.path);
            if (c && !overwrite) continue;
            todo.add(e.path);
            total += Math.max(0, e.size);
            lines.add(e.path + (c ? "（覆盖）" : ""));
        }
        if (todo.isEmpty()) { Ui.alert(this, "不用恢复", "勾选的文件 Kindle 上都有了（都跳过了）。"); return; }
        Ui.confirmFiles(this, "写回 Kindle？", "要往 Kindle 写 " + todo.size() + " 个文件，" + Ui.size(total) + "：", lines, "开始恢复", new Runnable() {
            @Override public void run() { doRestore(todo); }
        });
    }

    private void doRestore(final Set<String> todo) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        final Uri u = zipUri;
        Ui.ptask(this, "正在恢复…", new Ui.PJob() {
            @Override String run(Ui.Prog p) throws Exception {
                ZipInputStream z = new ZipInputStream(Downloads.open(BackupActivity.this, u));
                int done = 0;
                try {
                    ZipEntry e;
                    InputStream keep = new FilterInputStream(z) { @Override public void close() { } };
                    while ((e = z.getNextEntry()) != null) {
                        if (e.isDirectory() || !todo.contains(e.getName()) || !BackupManifest.safePath(e.getName())) continue;
                        done++;
                        p.msg("正在写回（" + done + "/" + todo.size() + "）" + e.getName());
                        fs.write(e.getName(), keep, e.getSize(), p);
                    }
                } finally { z.close(); }
                return "已写回 " + done + " 个文件。";
            }
        }, null);
    }
}
