package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 应用：数据线连着时把 APK 放进 veradroid/apps/（下次启动 VeraDroid 时 afterboot.sh 自动装进去，装好就删），列出排队中的、可取消；
 * Wi-Fi 连着时经传书服务上传 APK，Kindle 上直接安装。
 */
public class AppsActivity extends Activity {
    private static final int REQ_APK = 61;
    private List<KFile> queued;
    private boolean hasVd = true;

    /** 准备放进去的一个 APK（已拷到手机缓存） */
    private static final class Apk { File file; String name, label; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Fs fs = FsUtil.fs();
        if (fs == null || !fs.fullRoot()) return;
        Ui.bg(this, "正在读取…", new Ui.Job<List<KFile>>() {
            @Override List<KFile> run() throws Exception {
                hasVd = fs.stat(KPaths.VD) != null;
                List<KFile> ls = fs.ls(KPaths.APPS);
                List<KFile> r = new ArrayList<KFile>();
                if (ls != null) for (KFile f : ls) if (!f.folder && KPaths.isApk(f.name)) r.add(f);
                return r;
            }
            @Override void ok(List<KFile> r) { queued = r; render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "给 Kindle 装应用", true);
        Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。"); return; }
        Ui.para(body, "连接：" + s.label()).setTextColor(Ui.SUB);
        if (s instanceof WifiStore) {
            Ui.para(body, "Wi-Fi 连着：选好的 APK 会直接传到 Kindle 上安装，装的进度看 Kindle 屏幕（大应用要几分钟）。");
        } else if (!(s instanceof Fs) || !((Fs) s).fullRoot()) {
            Ui.para(body, "应用要放进 Kindle 根目录的 veradroid/apps，你当时只选了 documents 看不到。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层。");
            return;
        } else {
            Ui.para(body, "APK 会放进 Kindle 的 veradroid/apps 排队，拔线后下次启动 VeraDroid 时自动装上，装好就从这里删掉。").setTextColor(Ui.SUB);
            if (!hasVd) Ui.para(body, "这台 Kindle 上没找到 veradroid 文件夹，好像还没装 VeraDroid，先装好再来放应用。").setTextColor(Ui.WARN);
        }
        Ui.primary(body, "从手机文件里选 APK", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(AppsActivity.this, REQ_APK, "*/*", true); } });
        LinearLayout r0 = Ui.row(body);
        Ui.small(r0, "从手机已装的应用里选", new View.OnClickListener() { @Override public void onClick(View v) { pickInstalled(); } });

        if (s instanceof Fs) {
            Ui.header(body, queued == null ? "排队中的应用" : "排队中的应用（" + queued.size() + "）");
            if (queued != null && queued.isEmpty()) Ui.para(body, "没有。").setTextColor(Ui.SUB);
            if (queued != null) for (final KFile f : queued) {
                LinearLayout k = Ui.card(body);
                k.addView(Ui.text(this, f.name, 16, Ui.INK));
                k.addView(Ui.text(this, Ui.size(f.size) + (f.time > 0 ? " · " + Ui.time(f.time) : ""), 13, Ui.SUB));
                LinearLayout r = Ui.row(k);
                Ui.small(r, "取消安装", new View.OnClickListener() { @Override public void onClick(View v) { cancel(f); } });
            }
        }
    }

    private void cancel(final KFile f) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        List<String> l = new ArrayList<String>();
        l.add(f.path);
        Ui.confirmFiles(this, "不装这个了？", "从 Kindle 上删掉这个排队的安装包：", l, "删掉", new Runnable() {
            @Override public void run() {
                Ui.bg(AppsActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { fs.remove(f.path); return null; }
                    @Override void ok(Void v) { Ui.toast(AppsActivity.this, "已取消"); load(); }
                });
            }
        });
    }

    // ------------------------------------------------------------------ 选 APK
    private Apk describe(File f, String fallbackName) {
        Apk a = new Apk();
        a.file = f;
        PackageManager pm = getPackageManager();
        PackageInfo pi = null;
        try { pi = pm.getPackageArchiveInfo(f.getPath(), 0); } catch (Exception ignored) { }
        if (pi != null) {
            a.name = KPaths.safeApkName(pi.packageName);
            try {
                pi.applicationInfo.sourceDir = f.getPath();
                pi.applicationInfo.publicSourceDir = f.getPath();
                a.label = String.valueOf(pi.applicationInfo.loadLabel(pm)) + " " + (pi.versionName == null ? "" : pi.versionName);
            } catch (Exception e) { a.label = pi.packageName; }
        } else {
            a.name = KPaths.safeApkName(fallbackName);
            a.label = fallbackName + "（看不出是什么应用，可能不是完整的 APK）";
        }
        return a;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_APK || res != RESULT_OK) return;
        final List<Uri> us = Downloads.uris(data);
        if (us.isEmpty()) return;
        Ui.bg(this, "正在读取 APK…", new Ui.Job<List<Apk>>() {
            String skipped = "";
            @Override List<Apk> run() throws Exception {
                List<Apk> r = new ArrayList<Apk>();
                for (Uri u : us) {
                    String n = Lib.nameSize(AppsActivity.this, u)[0];
                    if (!KPaths.isApk(n)) { skipped += n + "\n"; continue; }
                    File f = File.createTempFile("apk", ".apk", getCacheDir());
                    MtpStore.copy(Downloads.open(AppsActivity.this, u), new FileOutputStream(f), -1, null);
                    r.add(describe(f, n));
                }
                return r;
            }
            @Override void ok(List<Apk> r) {
                if (!skipped.isEmpty()) Ui.toast(AppsActivity.this, "不是 APK，跳过了：" + skipped.trim());
                if (!r.isEmpty()) confirm(r);
            }
        });
    }

    private void pickInstalled() {
        PackageManager pm = getPackageManager();
        final List<ApplicationInfo> apps = new ArrayList<ApplicationInfo>();
        try {
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || ai.packageName.equals(getPackageName())) continue;
                if (ai.sourceDir == null || !new File(ai.sourceDir).canRead()) continue;
                apps.add(ai);
            }
        } catch (Exception e) { Ui.alert(this, "读不了", "这台手机不让读已装应用的列表。可以用“从手机文件里选 APK”。"); return; }
        if (apps.isEmpty()) { Ui.alert(this, "没找到", "没找到能拷出来的应用（有的手机不让列出已装应用）。"); return; }
        final List<String> labels = new ArrayList<String>();
        final PackageManager fpm = pm;
        Collections.sort(apps, new Comparator<ApplicationInfo>() {
            @Override public int compare(ApplicationInfo a, ApplicationInfo b) { return String.valueOf(a.loadLabel(fpm)).compareToIgnoreCase(String.valueOf(b.loadLabel(fpm))); }
        });
        for (ApplicationInfo ai : apps) labels.add(ai.loadLabel(pm) + (ai.splitSourceDirs != null && ai.splitSourceDirs.length > 0 ? "（拆分安装包，可能装不上）" : ""));
        new AlertDialog.Builder(this).setTitle("选一个应用").setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, final int w) {
                final ApplicationInfo ai = apps.get(w);
                if (ai.splitSourceDirs != null && ai.splitSourceDirs.length > 0) {
                    Ui.alert(AppsActivity.this, "这个应用拆成了好几个安装包", "手机上装的是“拆分安装包”（Google Play 下载的常见这样），只拷主包到 Kindle 多半装不上。建议从应用官网下载完整的 APK，再用“从手机文件里选 APK”。");
                    return;
                }
                Ui.bg(AppsActivity.this, "正在拷出安装包…", new Ui.Job<Apk>() {
                    @Override Apk run() throws Exception {
                        File f = File.createTempFile("apk", ".apk", getCacheDir());
                        MtpStore.copy(new FileInputStream(ai.sourceDir), new FileOutputStream(f), -1, null);
                        Apk a = describe(f, ai.packageName + ".apk");
                        a.name = KPaths.safeApkName(ai.packageName);
                        return a;
                    }
                    @Override void ok(Apk a) { List<Apk> l = new ArrayList<Apk>(); l.add(a); confirm(l); }
                });
            }
        }).show();
    }

    private void confirm(final List<Apk> apks) {
        final Store s = Conn.get();
        final boolean wifi = s instanceof WifiStore;
        List<String> lines = new ArrayList<String>();
        for (Apk a : apks) lines.add(a.label + "（" + Ui.size(a.file.length()) + "）" + (wifi ? "" : " → " + KPaths.join(KPaths.APPS, a.name)));
        Ui.confirmFiles(this, wifi ? "传到 Kindle 上安装？" : "放进 Kindle 排队安装？", wifi ? "经 Wi-Fi 上传，Kindle 收到后自动安装：" : "要写这些文件（同名的会被替换）：", lines, wifi ? "上传安装" : "放进去", new Runnable() {
            @Override public void run() {
                Ui.ptask(AppsActivity.this, "正在传到 Kindle…", new Ui.PJob() {
                    @Override String run(Ui.Prog p) throws Exception {
                        try {
                            for (Apk a : apks) {
                                p.msg("正在传：" + a.label);
                                FileInputStream in = new FileInputStream(a.file);
                                try {
                                    if (s instanceof WifiStore) ((WifiStore) s).api.upload("books", a.name, in, a.file.length(), p);
                                    else if (s instanceof Fs) ((Fs) s).write(KPaths.join(KPaths.APPS, a.name), in, a.file.length(), p);
                                    else throw new IOException("连接断了");
                                } finally { try { in.close(); } catch (Exception ignored) { } }
                            }
                        } finally { for (Apk a : apks) a.file.delete(); }
                        return wifi ? "已传到 Kindle，正在安装，看 Kindle 屏幕上的提示。" : "已放进 " + apks.size() + " 个。拔线后启动 VeraDroid 就会自动装上。";
                    }
                }, new Runnable() { @Override public void run() { load(); } });
            }
        });
    }
}
