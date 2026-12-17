package com.veradroid.manager;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;

import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.Progress;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 数据线 U 盘模式（PW2–PW4、KV、KO、KT2–KT4 等老机型）：手机把 Kindle 挂成 U 盘，
 * 用户用系统的“选择文件夹”（ACTION_OPEN_DOCUMENT_TREE）选中 Kindle 根目录或 documents，我们经存储访问框架读写。
 */
final class SafStore implements Store, RootAccess, Fs {
    private final ContentResolver cr;
    final Uri tree;
    private final String docsId;
    private final String rootLabel;
    /** Kindle 根目录（用户选的是根目录时）；只选了 documents 时为 null */
    private final String rootId;

    private SafStore(Context c, Uri tree, String docsId, String label, String rootId) {
        this.cr = c.getContentResolver(); this.tree = tree; this.docsId = docsId; this.rootLabel = label; this.rootId = rootId;
    }

    /** 选中的是 Kindle 根目录（里面有 documents）或者 documents 本身都行；都不是抛异常。 */
    static SafStore open(Context c, Uri tree) throws IOException {
        ContentResolver cr = c.getContentResolver();
        String top = DocumentsContract.getTreeDocumentId(tree);
        String name = nameOf(cr, tree, top);
        String docs = null;
        if ("documents".equalsIgnoreCase(name)) docs = top;
        else {
            for (String[] ch : kids(cr, tree, top)) if ("documents".equalsIgnoreCase(ch[1]) && Document.MIME_TYPE_DIR.equals(ch[2])) { docs = ch[0]; break; }
        }
        if (docs == null) throw new IOException("选中的文件夹里没有 documents。请选 Kindle 的根目录（打开后能看到 documents 文件夹的那一层）");
        return new SafStore(c, tree, docs, name == null ? "" : name, docs.equals(top) ? null : top);
    }

    private static String nameOf(ContentResolver cr, Uri tree, String id) {
        Cursor c = null;
        try {
            c = cr.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), new String[] { Document.COLUMN_DISPLAY_NAME }, null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally { if (c != null) c.close(); }
        return null;
    }

    /** 子项：{id, 名字, mime, 大小, 修改时间} */
    private static List<String[]> kids(ContentResolver cr, Uri tree, String parent) throws IOException {
        List<String[]> r = new ArrayList<String[]>();
        Cursor c = null;
        try {
            c = cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent),
                new String[] { Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED },
                null, null, null);
            if (c == null) throw new IOException("读不了 Kindle 的文件夹（U 盘可能已经拔掉了）");
            while (c.moveToNext()) r.add(new String[] { c.getString(0), c.getString(1), c.getString(2), c.isNull(3) ? "0" : String.valueOf(c.getLong(3)), c.isNull(4) ? "0" : String.valueOf(c.getLong(4)) });
        } catch (SecurityException e) {
            throw new IOException("没有 Kindle 文件夹的访问权限了，请重新选择");
        } catch (IllegalArgumentException e) {
            throw new IOException("Kindle 的 U 盘已经断开了");
        } finally { if (c != null) c.close(); }
        return r;
    }

    private String[] child(String parent, String name) throws IOException {
        for (String[] k : kids(cr, tree, parent)) if (name.equalsIgnoreCase(k[1])) return k;
        return null;
    }

    private Uri uri(String id) { return DocumentsContract.buildDocumentUriUsingTree(tree, id); }

    @Override public String kind() { return USB; }
    @Override public String label() { return "数据线（U 盘）" + (rootLabel.isEmpty() || rootLabel.equalsIgnoreCase("documents") ? "" : " · " + rootLabel); }
    @Override public boolean cable() { return true; }
    @Override public void close() { }

    /** 还能不能访问（拔线以后就不行了） */
    boolean alive() {
        try { kids(cr, tree, docsId); return true; } catch (Exception e) { return false; }
    }

    @Override public long free() {
        Cursor c = null;
        try {
            String auth = tree.getAuthority();
            String top = DocumentsContract.getTreeDocumentId(tree);
            c = cr.query(DocumentsContract.buildRootsUri(auth), new String[] { Root.COLUMN_DOCUMENT_ID, Root.COLUMN_AVAILABLE_BYTES }, null, null, null);
            long best = -1;
            int bestLen = -1;
            while (c != null && c.moveToNext()) {
                String rid = c.getString(0);
                if (rid != null && top.startsWith(rid) && rid.length() > bestLen && !c.isNull(1)) { best = c.getLong(1); bestLen = rid.length(); }
            }
            return best;
        } catch (Exception e) {
            return -1;
        } finally { if (c != null) c.close(); }
    }

    @Override public List<Item> list() throws IOException {
        List<Item> r = new ArrayList<Item>();
        for (String[] k : kids(cr, tree, docsId)) {
            if (k[1] == null || k[1].startsWith(".") || Document.MIME_TYPE_DIR.equals(k[2])) continue;
            Item it = new Item();
            it.name = k[1];
            it.size = Long.parseLong(k[3]);
            it.time = Long.parseLong(k[4]);
            it.handle = k[0];
            r.add(it);
        }
        return r;
    }

    private String ensureDir(String parent, String name) throws IOException {
        String[] d = child(parent, name);
        if (d != null) return d[0];
        Uri u = DocumentsContract.createDocument(cr, uri(parent), Document.MIME_TYPE_DIR, name);
        if (u == null) throw new IOException("建文件夹 " + name + " 失败");
        return DocumentsContract.getDocumentId(u);
    }

    private void write(String parent, String name, InputStream in, long len, KindleApi.Progress p) throws IOException {
        Uri u = DocumentsContract.createDocument(cr, uri(parent), "application/octet-stream", name);
        if (u == null) throw new IOException("在 Kindle 上建文件失败（空间不够？）");
        OutputStream o = cr.openOutputStream(u, "w");
        if (o == null) throw new IOException("写入 Kindle 失败");
        boolean ok = false;
        try {
            MtpStore.copy(in, o, len, p);
            ok = true;
        } finally {
            if (!ok) try { DocumentsContract.deleteDocument(cr, u); } catch (Exception ignored) { }
        }
        // 有的文件管理实现会按 mime 自动加后缀：名字不对就改回来
        String got = nameOf(cr, tree, DocumentsContract.getDocumentId(u));
        if (got != null && !got.equals(name)) try { DocumentsContract.renameDocument(cr, u, name); } catch (Exception ignored) { }
    }

    @Override public void put(String name, InputStream in, long len, boolean overwrite, KindleApi.Progress p) throws IOException {
        String[] old = child(docsId, name);
        String n = name;
        if (old != null) {
            if (overwrite) DocumentsContract.deleteDocument(cr, uri(old[0]));
            else {
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
                for (int i = 1; i < 100; i++) { n = base + " (" + i + ")" + ext; if (child(docsId, n) == null) break; }
            }
        }
        write(docsId, n, in, len, p);
    }

    @Override public void delete(Item it) throws IOException {
        if (!DocumentsContract.deleteDocument(cr, uri((String) it.handle))) throw new IOException("删除失败");
    }

    @Override public boolean exists(String name) throws IOException { return child(docsId, name) != null; }

    private String[] resolve(String rel) throws IOException {
        String cur = docsId;
        String[] k = null;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            k = child(cur, seg);
            if (k == null) return null;
            cur = k[0];
        }
        return k;
    }

    @Override public void fetch(String root, String relPath, OutputStream out, KindleApi.Progress p) throws IOException {
        if (!"kindle".equals(root)) throw new IOException("这本书在 VeraDroid 的安卓存储里，数据线看不到。请用 Wi-Fi 连接后再拉取");
        String[] k = resolve(relPath);
        if (k == null) throw new IOException("Kindle 上没找到这本书（可能已经删了或改了名字）");
        InputStream in = cr.openInputStream(uri(k[0]));
        if (in == null) throw new IOException("读取失败");
        MtpStore.copy(in, out, Long.parseLong(k[3]), p);
    }

    @Override public String readProgress() throws IOException {
        String[] k = resolve(Progress.DIR + "/" + Progress.FILE);
        if (k == null) return null;
        if (Long.parseLong(k[3]) > Progress.MAX_BYTES) throw new IOException("进度文件大得不正常");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        InputStream in = cr.openInputStream(uri(k[0]));
        if (in == null) throw new IOException("读取进度文件失败");
        MtpStore.copy(in, bo, -1, null);
        return new String(bo.toByteArray(), "UTF-8");
    }

    @Override public void writeInbox(String name, String json) throws IOException {
        String dir = ensureDir(ensureDir(docsId, Progress.DIR), Progress.INBOX);
        // 先写 .tmp，写完再改名为 .json（docs/progress-sync.md）
        String tmp = name.endsWith(".json") ? name.substring(0, name.length() - 5) + ".tmp" : name + ".tmp";
        String[] old = child(dir, tmp);
        if (old != null) DocumentsContract.deleteDocument(cr, uri(old[0]));
        old = child(dir, name);
        if (old != null) DocumentsContract.deleteDocument(cr, uri(old[0]));
        byte[] b = json.getBytes("UTF-8");
        write(dir, tmp, new java.io.ByteArrayInputStream(b), b.length, null);
        String[] t = child(dir, tmp);
        if (t == null) throw new IOException("写入失败");
        Uri renamed = DocumentsContract.renameDocument(cr, uri(t[0]), name);
        if (renamed == null) throw new IOException("改名失败");
    }

    // ------------------------------------------------------------------ 根目录（越狱向导）
    @Override public boolean hasRoot() { return rootId != null; }

    private List<Jailbreak.Entry> entries(String parent) throws IOException {
        List<Jailbreak.Entry> r = new ArrayList<Jailbreak.Entry>();
        for (String[] k : kids(cr, tree, parent)) r.add(new Jailbreak.Entry(k[1], Long.parseLong(k[3]), Document.MIME_TYPE_DIR.equals(k[2])));
        return r;
    }

    @Override public List<Jailbreak.Entry> listRoot() throws IOException {
        if (rootId == null) throw new IOException("你当时选的是 documents 文件夹，看不到 Kindle 根目录。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层");
        return entries(rootId);
    }

    @Override public List<Jailbreak.Entry> listDocs() throws IOException { return entries(docsId); }

    @Override public void deleteRoot(String name) throws IOException {
        if (rootId == null) throw new IOException("看不到 Kindle 根目录");
        String[] k = child(rootId, name);
        if (k != null && !DocumentsContract.deleteDocument(cr, uri(k[0]))) throw new IOException("删除 " + name + " 失败");
    }

    @Override public String readText(String rel, int max) throws IOException {
        if (rootId == null) return null;
        String cur = rootId;
        String[] k = null;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            k = child(cur, seg);
            if (k == null) return null;
            cur = k[0];
        }
        if (k == null) return null;
        InputStream in = cr.openInputStream(uri(k[0]));
        if (in == null) return null;
        try {
            byte[] b = new byte[max];
            int n = 0, r;
            while (n < max && (r = in.read(b, n, max - n)) > 0) n += r;
            return new String(b, 0, n, "UTF-8");
        } finally { in.close(); }
    }

    @Override public void writeZeros(String name, long size, KindleApi.Progress p, AtomicBoolean cancel) throws IOException {
        if (rootId == null) throw new IOException("看不到 Kindle 根目录，没法写占位文件");
        String[] old = child(rootId, name);
        if (old != null) DocumentsContract.deleteDocument(cr, uri(old[0]));
        Uri u = DocumentsContract.createDocument(cr, uri(rootId), "application/octet-stream", name);
        if (u == null) throw new IOException("在 Kindle 上建文件失败");
        boolean ok = false;
        OutputStream o = cr.openOutputStream(u, "w");
        if (o == null) throw new IOException("写入 Kindle 失败");
        try {
            byte[] zero = new byte[1 << 20];
            long done = 0;
            while (done < size) {
                if (cancel != null && cancel.get()) throw new IOException("已取消");
                int n = (int) Math.min(zero.length, size - done);
                o.write(zero, 0, n);
                done += n;
                if (p != null) p.update(done, size);
            }
            o.close();
            o = null;
            ok = true;
        } finally {
            if (o != null) try { o.close(); } catch (Exception ignored) { }
            if (!ok) try { DocumentsContract.deleteDocument(cr, u); } catch (Exception ignored) { }
        }
        String got = nameOf(cr, tree, DocumentsContract.getDocumentId(u));
        if (got != null && !got.equals(name)) try { DocumentsContract.renameDocument(cr, u, name); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ 按路径读写（Fs）
    @Override public boolean fullRoot() { return rootId != null; }

    private String startOf(String path, List<String> segs) throws IOException {
        for (String s : path.split("/")) if (!s.isEmpty()) segs.add(s);
        if (rootId != null) return rootId;
        if (segs.isEmpty() || !"documents".equalsIgnoreCase(segs.get(0)))
            throw new IOException("你当时选的是 documents 文件夹，看不到 " + path + "。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层");
        segs.remove(0);
        return docsId;
    }

    /** 文件夹 id；没有返回 null（create = 一路建出来） */
    private String dirId(String dir, boolean create) throws IOException {
        List<String> segs = new ArrayList<String>();
        String cur = startOf(dir, segs);
        for (String seg : segs) {
            String[] k = child(cur, seg);
            if (k == null) {
                if (!create) return null;
                cur = ensureDir(cur, seg);
                continue;
            }
            if (!Document.MIME_TYPE_DIR.equals(k[2])) throw new IOException(seg + " 不是文件夹");
            cur = k[0];
        }
        return cur;
    }

    /** {id, 名字, mime, 大小, 时间}；没有返回 null */
    private String[] objOf(String path) throws IOException {
        List<String> segs = new ArrayList<String>();
        String cur = startOf(path, segs);
        String[] k = null;
        for (String seg : segs) {
            k = child(cur, seg);
            if (k == null) return null;
            cur = k[0];
        }
        return k;
    }

    @Override public List<KFile> ls(String dir) throws IOException {
        String id = dirId(dir, false);
        if (id == null) return null;
        List<KFile> r = new ArrayList<KFile>();
        for (String[] k : kids(cr, tree, id)) {
            if (k[1] == null) continue;
            r.add(KFile.in(dir, k[1], Long.parseLong(k[3]), Long.parseLong(k[4]), Document.MIME_TYPE_DIR.equals(k[2])));
        }
        return r;
    }

    @Override public KFile stat(String path) throws IOException {
        String[] k = objOf(path);
        if (k == null) return null;
        return new KFile(path, Long.parseLong(k[3]), Long.parseLong(k[4]), Document.MIME_TYPE_DIR.equals(k[2]));
    }

    @Override public void read(String path, OutputStream out, KindleApi.Progress p) throws IOException {
        String[] k = objOf(path);
        if (k == null) throw new IOException("Kindle 上没有 " + path);
        InputStream in = cr.openInputStream(uri(k[0]));
        if (in == null) throw new IOException("读取失败：" + path);
        FsUtil.pump(in, out, Long.parseLong(k[3]), p);
    }

    @Override public void write(String path, InputStream in, long len, KindleApi.Progress p) throws IOException {
        int s = path.lastIndexOf('/');
        String name = path.substring(s + 1);
        String dir = dirId(s < 0 ? "" : path.substring(0, s), true);
        String[] old = child(dir, name);
        if (old != null) delTree(old);
        write(dir, name, in, len, p);
    }

    private void delTree(String[] k) throws IOException {
        try {
            if (DocumentsContract.deleteDocument(cr, uri(k[0]))) return;
        } catch (Exception ignored) { }
        if (Document.MIME_TYPE_DIR.equals(k[2])) {
            for (String[] c : kids(cr, tree, k[0])) delTree(c);
            try { if (DocumentsContract.deleteDocument(cr, uri(k[0]))) return; } catch (Exception ignored) { }
        }
        throw new IOException("删除 " + k[1] + " 失败");
    }

    @Override public void remove(String path) throws IOException {
        String[] k = objOf(path);
        if (k != null) delTree(k);
    }
}
