package com.veradroid.manager;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 存到手机的“下载”目录（Download/VeraDroid/）：Android 10+ 经 MediaStore（不用权限），更老的直接写文件（要存储权限，6.0–9 运行时申请）。
 * 另有系统文件选择器取回的多个 Uri 的小工具。
 */
final class Downloads {
    static final int REQ_PERM = 7101;
    static final String SUB = "VeraDroid";

    private Downloads() { }

    /** 还要不要申请存储权限（只有 6.0–9 要） */
    static boolean needPermission(Activity a) {
        return Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29
            && a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED;
    }

    static void askPermission(Activity a) {
        if (Build.VERSION.SDK_INT >= 23) a.requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQ_PERM);
    }

    /** 一个正在写的下载文件 */
    static final class Target {
        final OutputStream out;
        final String where;
        final Uri uri;
        private final File file;
        private final Context ctx;
        Target(Context c, OutputStream o, String where, Uri u, File f) { ctx = c; out = o; this.where = where; uri = u; file = f; }

        /** 写完了（ok=false 时删掉写了一半的） */
        void finish(boolean ok) {
            try { out.close(); } catch (Exception ignored) { }
            ContentResolver cr = ctx.getContentResolver();
            if (uri != null) {
                try {
                    if (ok) { ContentValues v = new ContentValues(); v.put("is_pending", 0); cr.update(uri, v, null, null); }
                    else cr.delete(uri, null, null);
                } catch (Exception ignored) { }
            } else if (file != null) {
                if (ok) MediaScannerConnection.scanFile(ctx, new String[] { file.getPath() }, null, null);
                else file.delete();
            }
        }
    }

    static Target create(Context c, String name, String mime) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put("_display_name", name);
            v.put("mime_type", mime);
            v.put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/" + SUB);
            v.put("is_pending", 1);
            Uri u = c.getContentResolver().insert(Uri.parse("content://media/external/downloads"), v);
            if (u == null) throw new IOException("没法在手机的下载目录里建文件");
            OutputStream o = c.getContentResolver().openOutputStream(u, "w");
            if (o == null) throw new IOException("没法写手机的下载目录");
            return new Target(c, o, "手机的“下载 / " + SUB + "”文件夹（" + name + "）", u, null);
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("没法建手机的下载目录（没给存储权限？）");
        File f = new File(dir, name);
        for (int i = 1; f.exists(); i++) {
            int d = name.lastIndexOf('.');
            f = new File(dir, (d > 0 ? name.substring(0, d) : name) + " (" + i + ")" + (d > 0 ? name.substring(d) : ""));
        }
        return new Target(c, new FileOutputStream(f), "手机的 Download/" + SUB + "/" + f.getName(), null, f);
    }

    // ------------------------------------------------------------------ 系统文件选择器
    static void pick(Activity a, int req, String mime, boolean multi) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        if (multi) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { a.startActivityForResult(i, req); }
        catch (Exception e) {
            Intent g = new Intent(Intent.ACTION_GET_CONTENT);
            g.addCategory(Intent.CATEGORY_OPENABLE);
            g.setType(mime);
            if (multi) g.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { a.startActivityForResult(g, req); }
            catch (Exception e2) { Ui.alert(a, "打不开文件选择", "这台手机没有系统的文件选择器。"); }
        }
    }

    static List<Uri> uris(Intent data) {
        List<Uri> us = new ArrayList<Uri>();
        if (data == null) return us;
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) us.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) us.add(data.getData());
        return us;
    }

    /** 选中文件的大小（系统没告诉就数一遍） */
    static long size(Context c, Uri u) throws IOException {
        long n = Long.parseLong(Lib.nameSize(c, u)[1]);
        if (n >= 0) return n;
        InputStream in = c.getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("读不了这个文件");
        try {
            byte[] b = new byte[65536];
            long t = 0;
            int k;
            while ((k = in.read(b)) > 0) t += k;
            return t;
        } finally { in.close(); }
    }

    static InputStream open(Context c, Uri u) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("读不了这个文件");
        return in;
    }

    /** 读整个小文件 */
    static byte[] bytes(Context c, Uri u, long max) throws IOException {
        InputStream in = open(c, u);
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) { bo.write(b, 0, k); if (bo.size() > max) throw new IOException("文件太大了"); }
            return bo.toByteArray();
        } finally { in.close(); }
    }
}
