package com.veradroid.manager;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.View;
import android.widget.LinearLayout;

import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;
import com.veradroid.manager.core.StarDict;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** 词典：StarDict 词典（文件夹或 .zip）校验后放进 documents/dict/&lt;书名&gt;/，给 VeraDroid 自带阅读器查词用；列出、删除。 */
public class DictActivity extends Activity {
    private static final int REQ_ZIP = 51, REQ_DIR = 52;

    /** Kindle 上已有的一本词典 */
    private static final class Have { String title = "", words = ""; final List<String> paths = new ArrayList<String>(); long size; }
    private List<Have> have;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        Ui.bg(this, "正在读取词典…", new Ui.Job<List<Have>>() {
            @Override List<Have> run() throws Exception {
                List<Have> r = new ArrayList<Have>();
                List<KFile> top = fs.ls(KPaths.DICT);
                if (top == null) return r;
                List<String> loose = new ArrayList<String>();
                Map<String, Long> sizes = new HashMap<String, Long>();
                for (KFile f : top) {
                    if (f.name.startsWith(".")) continue;
                    if (!f.folder) { loose.add(f.path); sizes.put(f.path, f.size); continue; }
                    Have h = new Have();
                    h.paths.add(f.path);
                    h.title = f.name;
                    List<KFile> in = fs.ls(f.path);
                    if (in != null) for (KFile x : in) {
                        h.size += Math.max(0, x.size);
                        if (!x.folder && x.name.toLowerCase().endsWith(".ifo") && h.words.isEmpty()) describe(fs, x.path, h);
                    }
                    if (h.words.isEmpty()) h.words = "没找到 .ifo（不是 StarDict 词典？）";
                    r.add(h);
                }
                for (StarDict.Dict d : StarDict.group(loose)) {
                    Have h = new Have();
                    h.paths.addAll(d.files);
                    h.title = d.base;
                    for (String p : d.files) h.size += sizes.containsKey(p) ? sizes.get(p) : 0;
                    if (d.ifo != null) describe(fs, d.ifo, h);
                    if (!d.complete()) h.words = "不完整：缺 " + d.missing();
                    r.add(h);
                }
                return r;
            }
            @Override void ok(List<Have> r) { have = r; render(); }
        });
    }

    private static void describe(Fs fs, String ifoPath, Have h) {
        StarDict.Ifo ifo = StarDict.parseIfo(FsUtil.readText(fs, ifoPath));
        if (ifo.valid) { h.title = ifo.bookname; h.words = ifo.wordcount + " 个词条"; }
    }

    private void render() {
        LinearLayout body = Ui.page(this, "词典", true);
        Fs fs = FsUtil.need(this, body, null);
        if (fs == null) return;
        Ui.para(body, "放 StarDict 格式的词典（每本是同名的 .ifo、.idx、.dict 或 .dict.dz 几个文件），VeraDroid 自带阅读器长按查词时用。会放进 Kindle 的 documents/dict/ 里，每本一个文件夹。").setTextColor(Ui.SUB);
        LinearLayout r = Ui.row(body);
        Ui.small(r, "从 zip 添加", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(DictActivity.this, REQ_ZIP, "*/*", true); } });
        Ui.small(r, "从文件夹添加", new View.OnClickListener() { @Override public void onClick(View v) {
            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_DIR); }
            catch (Exception e) { Ui.alert(DictActivity.this, "打不开", "这台手机没有系统的文件夹选择器，请把词典打包成 zip 再添加。"); }
        } });
        Ui.header(body, have == null ? "Kindle 上的词典" : "Kindle 上的词典（" + have.size() + "）");
        if (have != null && have.isEmpty()) Ui.para(body, "还没有。").setTextColor(Ui.SUB);
        if (have != null) for (final Have h : have) {
            LinearLayout k = Ui.card(body);
            k.addView(Ui.text(this, h.title, 17, Ui.INK));
            k.addView(Ui.text(this, h.words + " · " + Ui.size(h.size) + "\n" + (h.paths.size() == 1 ? h.paths.get(0) : h.paths.size() + " 个文件在 " + KPaths.DICT), 13, Ui.SUB));
            LinearLayout rr = Ui.row(k);
            Ui.small(rr, "删除", new View.OnClickListener() { @Override public void onClick(View v) { delete(h); } });
        }
    }

    private void delete(final Have h) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        List<String> lines = new ArrayList<String>();
        for (String p : h.paths) lines.add(p + (h.paths.size() == 1 ? "（整个文件夹）" : ""));
        Ui.confirmFiles(this, "删除词典“" + h.title + "”？", "删了不能恢复：", lines, "删除", new Runnable() {
            @Override public void run() {
                Ui.bg(DictActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { for (String p : h.paths) fs.remove(p); return null; }
                    @Override void ok(Void v) { Ui.toast(DictActivity.this, "已删除"); load(); }
                });
            }
        });
    }

    // ------------------------------------------------------------------ 添加：先拷到手机缓存里校验
    private static final class Ready { StarDict.Dict d; StarDict.Ifo ifo; String folder; Map<String, File> files = new HashMap<String, File>(); long size; }

    private File stageDir() {
        File d = new File(getCacheDir(), "dict-in");
        deleteTree(d);
        d.mkdirs();
        return d;
    }

    private static void deleteTree(File f) {
        File[] ks = f.listFiles();
        if (ks != null) for (File k : ks) deleteTree(k);
        f.delete();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_ZIP) {
            final List<Uri> us = Downloads.uris(data);
            if (us.isEmpty()) return;
            stage(new Stager() {
                @Override void fill(File dir, Map<String, File> got) throws Exception {
                    int n = 0;
                    for (Uri u : us) {
                        String name = Lib.nameSize(DictActivity.this, u)[0];
                        String prefix = "z" + (n++) + "/";
                        if (name.toLowerCase().endsWith(".zip")) {
                            ZipInputStream z = new ZipInputStream(Downloads.open(DictActivity.this, u));
                            try {
                                ZipEntry e;
                                while ((e = z.getNextEntry()) != null) {
                                    if (e.isDirectory()) continue;
                                    String p = e.getName().replace('\\', '/');
                                    String leaf = p.substring(p.lastIndexOf('/') + 1);
                                    if (p.contains("..") || StarDict.split(leaf) == null || p.contains("__MACOSX")) continue;
                                    File f = new File(dir, "f" + got.size());
                                    MtpStore.copy(new java.io.FilterInputStream(z) { @Override public void close() { } }, new FileOutputStream(f), -1, null);
                                    got.put(prefix + p, f);
                                }
                            } finally { z.close(); }
                        } else if (StarDict.split(name) != null) {
                            // 直接多选了 .ifo / .idx / .dict 几个文件也行
                            File f = new File(dir, "f" + got.size());
                            MtpStore.copy(Downloads.open(DictActivity.this, u), new FileOutputStream(f), -1, null);
                            got.put("sel/" + name, f);
                        } else throw new IOException(name + " 不是 zip，也不是词典文件（电脑上的 .tar.gz 请先解开或改成 zip）");
                    }
                }
            });
        } else if (req == REQ_DIR && data.getData() != null) {
            final Uri tree = data.getData();
            stage(new Stager() {
                @Override void fill(File dir, Map<String, File> got) throws Exception {
                    ContentResolver cr = getContentResolver();
                    String top = DocumentsContract.getTreeDocumentId(tree);
                    copyTree(cr, tree, top, "", dir, got, 0);
                }
            });
        }
    }

    private void copyTree(ContentResolver cr, Uri tree, String id, String rel, File dir, Map<String, File> got, int depth) throws IOException {
        Cursor c = cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            new String[] { DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE }, null, null, null);
        if (c == null) throw new IOException("读不了这个文件夹");
        List<String[]> kids = new ArrayList<String[]>();
        try { while (c.moveToNext()) kids.add(new String[] { c.getString(0), c.getString(1), c.getString(2) }); } finally { c.close(); }
        for (String[] k : kids) {
            if (k[1] == null || k[1].startsWith(".")) continue;
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(k[2])) {
                if (depth < 2) copyTree(cr, tree, k[0], rel + k[1] + "/", dir, got, depth + 1);
                continue;
            }
            if (StarDict.split(k[1]) == null) continue;
            File f = new File(dir, "f" + got.size());
            InputStream in = cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, k[0]));
            if (in == null) throw new IOException("读不了 " + k[1]);
            MtpStore.copy(in, new FileOutputStream(f), -1, null);
            got.put(rel + k[1], f);
        }
    }

    private abstract static class Stager { abstract void fill(File dir, Map<String, File> got) throws Exception; }

    private void stage(final Stager st) {
        Ui.bg(this, "正在检查词典…", new Ui.Job<List<Ready>>() {
            String problems = "";
            @Override List<Ready> run() throws Exception {
                Map<String, File> got = new HashMap<String, File>();
                st.fill(stageDir(), got);
                List<Ready> ok = new ArrayList<Ready>();
                List<StarDict.Dict> ds = StarDict.group(new ArrayList<String>(got.keySet()));
                if (ds.isEmpty()) throw new IOException("里面没找到 StarDict 词典文件（.ifo / .idx / .dict）");
                List<String> usedFolders = new ArrayList<String>();
                for (StarDict.Dict d : ds) {
                    StarDict.Ifo ifo = null;
                    if (d.ifo != null) ifo = StarDict.parseIfo(read(got.get(d.ifo)));
                    String prob = StarDict.problem(d, ifo, d.idx == null ? -1 : got.get(d.idx).length());
                    if (prob != null) { problems += d.base + "：" + prob + "\n"; continue; }
                    Ready r = new Ready();
                    r.d = d;
                    r.ifo = ifo;
                    String folder = StarDict.folderName(ifo, d.base);
                    String f0 = folder;
                    for (int i = 2; usedFolders.contains(folder.toLowerCase()); i++) folder = f0 + " " + i;
                    usedFolders.add(folder.toLowerCase());
                    r.folder = KPaths.join(KPaths.DICT, folder);
                    for (String p : d.files) {
                        File f = got.get(p);
                        r.files.put(KPaths.join(r.folder, p.substring(p.lastIndexOf('/') + 1)), f);
                        r.size += f.length();
                    }
                    ok.add(r);
                }
                return ok;
            }
            @Override void ok(List<Ready> ok) {
                if (ok.isEmpty()) { Ui.alert(DictActivity.this, "没有能用的词典", problems.trim()); return; }
                confirm(ok, problems);
            }
        });
    }

    private static String read(File f) throws IOException {
        if (f == null || f.length() > 1024 * 1024) return "";
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            return new String(b, 0, n, "UTF-8");
        } finally { in.close(); }
    }

    private void confirm(final List<Ready> ok, String problems) {
        List<String> lines = new ArrayList<String>();
        for (Ready r : ok) {
            lines.add("《" + r.ifo.bookname + "》" + r.ifo.wordcount + " 个词条，" + Ui.size(r.size) + " → " + r.folder + "/");
            for (String p : r.files.keySet()) lines.add("    " + p.substring(p.lastIndexOf('/') + 1));
        }
        String intro = "要往 Kindle 写这些（同名文件夹里的同名文件会被替换）：";
        if (!problems.isEmpty()) intro = "这几本有问题，跳过：\n" + problems.trim() + "\n\n" + intro;
        Ui.confirmFiles(this, "添加 " + ok.size() + " 本词典？", intro, lines, "添加", new Runnable() {
            @Override public void run() {
                final Fs fs = FsUtil.fs();
                if (fs == null) return;
                Ui.ptask(DictActivity.this, "正在放进 Kindle…", new Ui.PJob() {
                    @Override String run(Ui.Prog p) throws Exception {
                        try {
                            for (Ready r : ok) for (Map.Entry<String, File> e : r.files.entrySet()) {
                                p.msg("正在放进 Kindle：" + e.getKey());
                                fs.write(e.getKey(), new FileInputStream(e.getValue()), e.getValue().length(), p);
                            }
                        } finally { deleteTree(new File(getCacheDir(), "dict-in")); }
                        return "已添加 " + ok.size() + " 本词典。拔线后在 VeraDroid 阅读器里长按查词就能用。";
                    }
                }, new Runnable() { @Override public void run() { load(); } });
            }
        });
    }
}
