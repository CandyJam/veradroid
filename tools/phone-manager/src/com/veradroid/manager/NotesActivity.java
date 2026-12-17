package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.veradroid.manager.core.Clippings;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 笔记导出：documents/My Clippings.txt → 每本书一个 Markdown；加上 VeraDroid 自带阅读器导出的笔记（数据线能看到时）。可分享单本，或全部打包存到手机下载目录。 */
public class NotesActivity extends Activity {
    private List<Clippings.Book> books;
    /** VeraDroid 阅读器的笔记：{文件名, 内容} */
    private final List<String[]> vdNotes = new ArrayList<String[]>();
    private String note = "";
    private Runnable afterPermission;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private static String now() { return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date()); }

    private void load() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在读取标注…", new Ui.Job<List<Clippings.Book>>() {
            final List<String[]> vd = new ArrayList<String[]>();
            String why = "";
            @Override List<Clippings.Book> run() throws Exception {
                List<Clippings.Book> r = new ArrayList<Clippings.Book>();
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    s.fetch("kindle", "My Clippings.txt", bo, null);
                    r = Clippings.books(Clippings.parse(Clippings.decode(bo.toByteArray())));
                } catch (IOException e) {
                    why = "没读到 documents/My Clippings.txt（在 Kindle 原生阅读器里标注过才会有）。";
                }
                if (s instanceof Fs && ((Fs) s).fullRoot()) {
                    Fs fs = (Fs) s;
                    try {
                        List<KFile> ls = fs.ls(KPaths.VD_NOTES);
                        if (ls != null) for (KFile f : ls) {
                            if (f.folder || !f.name.toLowerCase().endsWith(".md")) continue;
                            byte[] b = FsUtil.readBytes(fs, f.path, 4L * 1024 * 1024);
                            if (b != null) vd.add(new String[] { f.name, new String(b, "UTF-8") });
                        }
                    } catch (IOException ignored) { }   // 有的机型 system/veradroid 是镜像文件，USB 上看不到里面
                } else if (s instanceof WifiStore) {
                    why += (why.isEmpty() ? "" : "\n") + "VeraDroid 阅读器的笔记要用数据线才能一起导出。";
                }
                return r;
            }
            @Override void ok(List<Clippings.Book> r) {
                books = r;
                vdNotes.clear();
                vdNotes.addAll(vd);
                note = why;
                render();
            }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "笔记导出", true);
        Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。"); return; }
        if (books == null) return;
        Ui.para(body, "把 Kindle 上的标注和笔记整理成每本书一个 Markdown 文件，可以分享到笔记软件，或全部存到手机。").setTextColor(Ui.SUB);
        if (!note.isEmpty()) Ui.para(body, note).setTextColor(Ui.WARN);
        if (!books.isEmpty() || !vdNotes.isEmpty())
            Ui.primary(body, "全部存到手机下载目录", new View.OnClickListener() { @Override public void onClick(View v) { withPermission(new Runnable() { @Override public void run() { saveAll(); } }); } });

        Ui.header(body, "Kindle 原生标注（" + books.size() + " 本书）");
        if (books.isEmpty()) Ui.para(body, "没有。").setTextColor(Ui.SUB);
        for (final Clippings.Book b : books) {
            LinearLayout k = Ui.card(body);
            k.addView(Ui.text(this, b.title, 17, Ui.INK));
            k.addView(Ui.text(this, (b.author.isEmpty() ? "" : b.author + " · ") + "标注 " + b.count(Clippings.HIGHLIGHT) + " 条，笔记 " + b.count(Clippings.NOTE) + " 条", 13, Ui.SUB));
            LinearLayout r = Ui.row(k);
            Ui.small(r, "分享", new View.OnClickListener() { @Override public void onClick(View v) { share(b.title, Clippings.markdown(b, now())); } });
        }
        if (s instanceof Fs) {
            Ui.header(body, "VeraDroid 阅读器的笔记（" + vdNotes.size() + "）");
            if (vdNotes.isEmpty()) Ui.para(body, "没找到（" + KPaths.VD_NOTES + "）。有的机型 USB 上看不到 VeraDroid 的数据，可以在 Kindle 上用 VeraDroid 阅读器自己导出。").setTextColor(Ui.SUB);
            for (final String[] n : vdNotes) {
                LinearLayout k = Ui.card(body);
                k.addView(Ui.text(this, n[0], 16, Ui.INK));
                LinearLayout r = Ui.row(k);
                Ui.small(r, "分享", new View.OnClickListener() { @Override public void onClick(View v) { share(KPaths.base(n[0]), n[1]); } });
            }
        }
        LinearLayout r = Ui.row(body);
        Ui.small(r, "刷新", new View.OnClickListener() { @Override public void onClick(View v) { load(); } });
    }

    private void share(String title, String md) {
        if (md.length() > 300000) { Ui.alert(this, "太长了", "这本的笔记太多，没法直接分享。请用“全部存到手机下载目录”，再从文件管理里发送。"); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, title + " · 笔记");
        i.putExtra(Intent.EXTRA_TEXT, md);
        try { startActivity(Intent.createChooser(i, "分享笔记")); } catch (Exception e) { Ui.alert(this, "分享不了", "手机上没有能接收文字的应用。"); }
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

    private void saveAll() {
        final String name = "Kindle笔记-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".zip";
        final List<Clippings.Book> bs = books;
        final List<String[]> vd = new ArrayList<String[]>(vdNotes);
        Ui.bg(this, "正在导出…", new Ui.Job<String>() {
            @Override String run() throws Exception {
                Downloads.Target t = Downloads.create(NotesActivity.this, name, "application/zip");
                boolean ok = false;
                try {
                    ZipOutputStream z = new ZipOutputStream(t.out);
                    Set<String> used = new HashSet<String>();
                    String at = now();
                    for (Clippings.Book b : bs) {
                        z.putNextEntry(new ZipEntry("Kindle 标注/" + unique(used, Clippings.fileName(b))));
                        z.write(Clippings.markdown(b, at).getBytes("UTF-8"));
                        z.closeEntry();
                    }
                    for (String[] n : vd) {
                        z.putNextEntry(new ZipEntry("VeraDroid 笔记/" + unique(used, KPaths.safeName(n[0], "笔记.md"))));
                        z.write(n[1].getBytes("UTF-8"));
                        z.closeEntry();
                    }
                    z.finish();
                    z.flush();
                    ok = true;
                } finally { t.finish(ok); }
                return "导出了 " + bs.size() + " 本书的标注" + (vd.isEmpty() ? "" : "和 " + vd.size() + " 个 VeraDroid 笔记") + "，存在" + t.where + "。";
            }
            @Override void ok(String msg) { Ui.alert(NotesActivity.this, "导出好了", msg); }
        });
    }

    private static String unique(Set<String> used, String n) {
        String r = n;
        for (int i = 2; !used.add(r.toLowerCase()); i++) r = KPaths.base(n) + " " + i + ".md";
        return r;
    }
}
