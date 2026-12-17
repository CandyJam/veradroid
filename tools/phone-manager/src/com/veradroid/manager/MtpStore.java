package com.veradroid.manager;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.mtp.MtpConstants;
import android.mtp.MtpDevice;
import android.mtp.MtpDeviceInfo;
import android.mtp.MtpObjectInfo;
import android.mtp.MtpStorageInfo;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.Progress;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 数据线 MTP（PW5 / PW6 / KT5 / KT6 / Scribe / Colorsoft 等新机型，固件 5.16+）。
 * 用 android.mtp.MtpDevice：getObjectHandles 列目录、importFile 下载、sendObjectInfo + sendObject 上传（Android 7.0+）、deleteObject。
 */
final class MtpStore implements Store, RootAccess, Fs {
    private static final int ROOT = 0xFFFFFFFF;
    private final Context ctx;
    private final MtpDevice dev;
    private final UsbDeviceConnection conn;
    private final int storage;
    private int docs = -1;
    private String model = "", serial = "";

    private MtpStore(Context c, MtpDevice d, UsbDeviceConnection conn, int storage) {
        this.ctx = c.getApplicationContext(); this.dev = d; this.conn = conn; this.storage = storage;
    }

    static MtpStore open(Context c, UsbDevice ud) throws IOException {
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        UsbDeviceConnection conn = um.openDevice(ud);
        if (conn == null) throw new IOException("打不开数据线连接（可能被手机自带的“文件传输”占用了，请关掉文件管理器后重新插线）");
        MtpDevice d = new MtpDevice(ud);
        if (!d.open(conn)) { conn.close(); throw new IOException("Kindle 没有响应 MTP。请确认 Kindle 停在原生书库界面（不是在 VeraDroid 里），然后重新插线"); }
        int[] ids = d.getStorageIds();
        if (ids == null || ids.length == 0) { d.close(); throw new IOException("Kindle 还没准备好存储，请解锁 Kindle 屏幕后重新插线"); }
        MtpStore s = new MtpStore(c, d, conn, ids[0]);
        MtpDeviceInfo di = d.getDeviceInfo();
        if (di != null) s.model = di.getModel() == null ? "" : di.getModel().trim();
        if (di != null) s.serial = di.getSerialNumber() == null ? "" : di.getSerialNumber().trim();
        s.docs = s.findDocs();
        return s;
    }

    String model() { return model; }
    /** MTP 设备信息里的序列号（Kindle 的序列号，能认出具体机型） */
    String serial() { return serial; }

    @Override public String kind() { return MTP; }
    @Override public String label() { return "数据线（MTP）" + (model.isEmpty() ? "" : " · " + model); }
    @Override public boolean cable() { return true; }
    @Override public void close() { try { dev.close(); } catch (Exception ignored) { } }

    @Override public long free() {
        MtpStorageInfo si = dev.getStorageInfo(storage);
        return si == null ? -1 : si.getFreeSpace();
    }

    private List<MtpObjectInfo> children(int parent) {
        List<MtpObjectInfo> r = new ArrayList<MtpObjectInfo>();
        int[] hs = dev.getObjectHandles(storage, 0, parent);
        if (hs == null) return r;
        for (int h : hs) {
            MtpObjectInfo oi = dev.getObjectInfo(h);
            if (oi != null) r.add(oi);
        }
        return r;
    }

    private MtpObjectInfo child(int parent, String name) {
        for (MtpObjectInfo oi : children(parent)) if (name.equalsIgnoreCase(oi.getName())) return oi;
        return null;
    }

    private int findDocs() throws IOException {
        MtpObjectInfo d = child(ROOT, "documents");
        if (d == null) {
            // 有的固件只把 documents 的内容当根目录给出来：根目录里有书 / .sdr 文件夹就当它是 documents
            for (MtpObjectInfo oi : children(ROOT)) {
                String n = oi.getName() == null ? "" : oi.getName().toLowerCase();
                if (n.endsWith(".azw3") || n.endsWith(".mobi") || n.endsWith(".kfx") || n.endsWith(".sdr")) return ROOT;
            }
            throw new IOException("在 Kindle 上没找到 documents 文件夹");
        }
        return d.getObjectHandle();
    }

    private int ensureDir(int parent, String name) throws IOException {
        MtpObjectInfo d = child(parent, name);
        if (d != null) return d.getObjectHandle();
        requireN();
        MtpObjectInfo info = new MtpObjectInfo.Builder()
            .setName(name).setFormat(MtpConstants.FORMAT_ASSOCIATION).setParent(parent == ROOT ? 0 : parent)
            .setStorageId(storage).setAssociationType(MtpConstants.ASSOCIATION_TYPE_GENERIC_FOLDER)
            .setDateModified(System.currentTimeMillis()).build();
        MtpObjectInfo made = dev.sendObjectInfo(info);
        if (made == null) throw new IOException("在 Kindle 上建文件夹 " + name + " 失败");
        return made.getObjectHandle();
    }

    private static void requireN() throws IOException {
        if (Build.VERSION.SDK_INT < 24) throw new IOException("手机系统太旧（需要 Android 7.0 以上）才能经 MTP 往 Kindle 写文件；可以改用 Wi-Fi");
    }

    @Override public List<Item> list() {
        List<Item> r = new ArrayList<Item>();
        for (MtpObjectInfo oi : children(docs)) {
            String n = oi.getName();
            if (n == null || n.startsWith(".") || oi.getFormat() == MtpConstants.FORMAT_ASSOCIATION) continue;
            Item it = new Item();
            it.name = n;
            it.size = sizeOf(oi);
            it.time = oi.getDateModified();
            it.handle = oi.getObjectHandle();
            r.add(it);
        }
        return r;
    }

    private static long sizeOf(MtpObjectInfo oi) {
        if (Build.VERSION.SDK_INT >= 24) return oi.getCompressedSizeLong();
        return oi.getCompressedSize() & 0xffffffffL;
    }

    private void send(int parent, String name, File src) throws IOException {
        requireN();
        MtpObjectInfo info = new MtpObjectInfo.Builder()
            .setName(name).setFormat(MtpConstants.FORMAT_UNDEFINED).setParent(parent == ROOT ? 0 : parent)
            .setStorageId(storage).setCompressedSize(src.length()).setDateModified(System.currentTimeMillis()).build();
        MtpObjectInfo made = dev.sendObjectInfo(info);
        if (made == null) throw new IOException("Kindle 拒绝接收 " + name + "（空间不够或文件名不行？）");
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            if (!dev.sendObject(made.getObjectHandle(), src.length(), pfd)) {
                dev.deleteObject(made.getObjectHandle());
                throw new IOException("写入 Kindle 失败：" + name);
            }
        } finally {
            pfd.close();
        }
    }

    @Override public void put(String name, InputStream in, long len, boolean overwrite, KindleApi.Progress p) throws IOException {
        requireN();
        // MTP 要先知道大小、再整块发：先落到手机的临时文件
        File tmp = File.createTempFile("upload", ".bin", ctx.getCacheDir());
        try {
            copy(in, new FileOutputStream(tmp), len, p);
            MtpObjectInfo old = child(docs, name);
            String finalName = name;
            if (old != null) {
                if (overwrite) dev.deleteObject(old.getObjectHandle());
                else finalName = freeName(name);
            }
            send(docs, finalName, tmp);
        } finally {
            tmp.delete();
        }
    }

    private String freeName(String name) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 100; i++) { String n = base + " (" + i + ")" + ext; if (child(docs, n) == null) return n; }
        return base + "-" + System.currentTimeMillis() + ext;
    }

    static void copy(InputStream in, OutputStream out, long len, KindleApi.Progress p) throws IOException {
        try {
            byte[] b = new byte[65536];
            long done = 0;
            int k;
            while ((k = in.read(b)) > 0) {
                out.write(b, 0, k);
                done += k;
                if (p != null) p.update(done, len);
            }
        } finally {
            out.close();
            in.close();
        }
    }

    @Override public void delete(Item it) throws IOException {
        if (!dev.deleteObject((Integer) it.handle)) throw new IOException("删除失败");
    }

    @Override public boolean exists(String name) { return child(docs, name) != null; }

    private MtpObjectInfo resolve(String rel) {
        int cur = docs;
        MtpObjectInfo oi = null;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            oi = child(cur, seg);
            if (oi == null) return null;
            cur = oi.getObjectHandle();
        }
        return oi;
    }

    @Override public void fetch(String root, String relPath, OutputStream out, KindleApi.Progress p) throws IOException {
        if (!"kindle".equals(root)) throw new IOException("这本书在 VeraDroid 的安卓存储里，数据线看不到。请用 Wi-Fi 连接后再拉取");
        MtpObjectInfo oi = resolve(relPath);
        if (oi == null) throw new IOException("Kindle 上没找到这本书（可能已经删了或改了名字）");
        File tmp = File.createTempFile("download", ".bin", ctx.getCacheDir());
        try {
            if (p != null) p.update(0, sizeOf(oi));
            if (!dev.importFile(oi.getObjectHandle(), tmp.getPath())) throw new IOException("从 Kindle 读取失败");
            copy(new FileInputStream(tmp), out, tmp.length(), null);
            if (p != null) p.update(tmp.length(), tmp.length());
        } finally {
            tmp.delete();
        }
    }

    @Override public String readProgress() throws IOException {
        MtpObjectInfo oi = resolve(Progress.DIR + "/" + Progress.FILE);
        if (oi == null) return null;
        long n = sizeOf(oi);
        if (n > Progress.MAX_BYTES) throw new IOException("进度文件大得不正常");
        byte[] b = dev.getObject(oi.getObjectHandle(), (int) n);
        if (b == null) throw new IOException("读取进度文件失败");
        return new String(b, "UTF-8");
    }

    @Override public void writeInbox(String name, String json) throws IOException {
        // MTP 里没法改名：先写 .tmp 再改名做不到。好在插着数据线时 Kindle 停在原生界面、VeraHome 不在运行，不会读到半个文件
        int dir = ensureDir(ensureDir(docs, Progress.DIR), Progress.INBOX);
        File tmp = File.createTempFile("inbox", ".json", ctx.getCacheDir());
        try {
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(json.getBytes("UTF-8"));
            fo.close();
            MtpObjectInfo old = child(dir, name);
            if (old != null) dev.deleteObject(old.getObjectHandle());
            send(dir, name, tmp);
        } finally {
            tmp.delete();
        }
    }

    // ------------------------------------------------------------------ 根目录（越狱向导）
    @Override public boolean hasRoot() { return docs != ROOT; }

    private List<Jailbreak.Entry> entries(int parent) {
        List<Jailbreak.Entry> r = new ArrayList<Jailbreak.Entry>();
        for (MtpObjectInfo oi : children(parent)) r.add(new Jailbreak.Entry(oi.getName(), sizeOf(oi), oi.getFormat() == MtpConstants.FORMAT_ASSOCIATION));
        return r;
    }

    @Override public List<Jailbreak.Entry> listRoot() throws IOException {
        if (!hasRoot()) throw new IOException("这台 Kindle 的数据线只给出了 documents，看不到根目录");
        return entries(ROOT);
    }

    @Override public List<Jailbreak.Entry> listDocs() { return entries(docs); }

    private void deleteTree(MtpObjectInfo oi) throws IOException {
        if (dev.deleteObject(oi.getObjectHandle())) return;
        // 有的设备不让直接删非空文件夹：先删里面的
        if (oi.getFormat() == MtpConstants.FORMAT_ASSOCIATION) {
            for (MtpObjectInfo c : children(oi.getObjectHandle())) deleteTree(c);
            if (dev.deleteObject(oi.getObjectHandle())) return;
        }
        throw new IOException("删除 " + oi.getName() + " 失败");
    }

    @Override public void deleteRoot(String name) throws IOException {
        MtpObjectInfo oi = child(hasRoot() ? ROOT : docs, name);
        if (oi != null) deleteTree(oi);
    }

    @Override public String readText(String rel, int max) throws IOException {
        if (!hasRoot()) return null;
        int cur = ROOT;
        MtpObjectInfo oi = null;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            oi = child(cur, seg);
            if (oi == null) return null;
            cur = oi.getObjectHandle();
        }
        if (oi == null) return null;
        long n = Math.min(sizeOf(oi), max);
        byte[] b = dev.getObject(oi.getObjectHandle(), (int) n);
        return b == null ? null : new String(b, 0, (int) Math.min(b.length, n), "UTF-8");
    }

    @Override public void writeZeros(String name, long size, KindleApi.Progress p, AtomicBoolean cancel) throws IOException {
        requireN();
        if (!hasRoot()) throw new IOException("看不到 Kindle 根目录，没法写占位文件");
        if (cancel != null && cancel.get()) throw new IOException("已取消");
        // MTP 要整块发：在手机上建一个稀疏文件（不真的占手机空间）再发过去
        File tmp = File.createTempFile("filler", ".dat", ctx.getCacheDir());
        try {
            RandomAccessFile raf = new RandomAccessFile(tmp, "rw");
            try { raf.setLength(size); } finally { raf.close(); }
            if (p != null) p.update(0, size);
            MtpObjectInfo old = child(ROOT, name);
            if (old != null) dev.deleteObject(old.getObjectHandle());
            send(ROOT, name, tmp);
            if (p != null) p.update(size, size);
        } finally {
            tmp.delete();
        }
    }

    // ------------------------------------------------------------------ 按路径读写（Fs）
    @Override public boolean fullRoot() { return hasRoot(); }

    /** 路径 → 起点句柄和剩下的各段；看不到这个路径抛异常 */
    private int startOf(String path, List<String> segs) throws IOException {
        for (String s : path.split("/")) if (!s.isEmpty()) segs.add(s);
        if (hasRoot()) return ROOT;
        if (segs.isEmpty() || !"documents".equalsIgnoreCase(segs.get(0))) throw new IOException("这台 Kindle 的数据线只给出了 documents，看不到 " + path);
        segs.remove(0);
        return docs;
    }

    /** 文件夹句柄；没有返回 null（create = 一路建出来） */
    private Integer dirHandle(String dir, boolean create) throws IOException {
        List<String> segs = new ArrayList<String>();
        int cur = startOf(dir, segs);
        for (String seg : segs) {
            MtpObjectInfo oi = child(cur, seg);
            if (oi == null) {
                if (!create) return null;
                cur = ensureDir(cur, seg);
                continue;
            }
            if (oi.getFormat() != MtpConstants.FORMAT_ASSOCIATION) throw new IOException(seg + " 不是文件夹");
            cur = oi.getObjectHandle();
        }
        return cur;
    }

    private MtpObjectInfo objOf(String path) throws IOException {
        List<String> segs = new ArrayList<String>();
        int cur = startOf(path, segs);
        MtpObjectInfo oi = null;
        for (String seg : segs) {
            oi = child(cur, seg);
            if (oi == null) return null;
            cur = oi.getObjectHandle();
        }
        return oi;
    }

    @Override public List<KFile> ls(String dir) throws IOException {
        Integer h = dirHandle(dir, false);
        if (h == null) return null;
        List<KFile> r = new ArrayList<KFile>();
        for (MtpObjectInfo oi : children(h)) {
            if (oi.getName() == null) continue;
            r.add(KFile.in(dir, oi.getName(), sizeOf(oi), oi.getDateModified(), oi.getFormat() == MtpConstants.FORMAT_ASSOCIATION));
        }
        return r;
    }

    @Override public KFile stat(String path) throws IOException {
        MtpObjectInfo oi = objOf(path);
        if (oi == null) return null;
        return new KFile(path, sizeOf(oi), oi.getDateModified(), oi.getFormat() == MtpConstants.FORMAT_ASSOCIATION);
    }

    @Override public void read(String path, OutputStream out, KindleApi.Progress p) throws IOException {
        MtpObjectInfo oi = objOf(path);
        if (oi == null) throw new IOException("Kindle 上没有 " + path);
        File tmp = File.createTempFile("read", ".bin", ctx.getCacheDir());
        try {
            if (p != null) p.update(0, sizeOf(oi));
            if (!dev.importFile(oi.getObjectHandle(), tmp.getPath())) throw new IOException("从 Kindle 读取失败：" + path);
            FsUtil.pump(new FileInputStream(tmp), out, tmp.length(), null);
            if (p != null) p.update(tmp.length(), tmp.length());
        } finally {
            tmp.delete();
        }
    }

    @Override public void write(String path, InputStream in, long len, KindleApi.Progress p) throws IOException {
        requireN();
        String name = path.substring(path.lastIndexOf('/') + 1);
        File tmp = File.createTempFile("write", ".bin", ctx.getCacheDir());
        try {
            copy(in, new FileOutputStream(tmp), len, p);
            int dir = dirHandle(path.lastIndexOf('/') < 0 ? "" : path.substring(0, path.lastIndexOf('/')), true);
            MtpObjectInfo old = child(dir, name);
            if (old != null) deleteTree(old);
            send(dir, name, tmp);
        } finally {
            tmp.delete();
        }
    }

    @Override public void remove(String path) throws IOException {
        MtpObjectInfo oi = objOf(path);
        if (oi != null) deleteTree(oi);
    }
}
