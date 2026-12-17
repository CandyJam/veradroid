// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

/**
 * Requests to the host that must not be forgeable by other Android apps (host side: boot/lib/webadmin.sh).
 *
 * The command FIFO (/dev/kfb/ctl/cmd) is writable by every app in the container, so for anything with root-level
 * effects (SSH keys, starting SSH, auto-update) or private output (screen, logs) the FIFO only carries a random id:
 * the request itself sits in this app's private files dir (hostreq/<id>.req, 0700 dir), which the host checks is a
 * plain file owned by VeraHome's uid. The answer comes back in /dev/kfb/wa/<id>.out, a root-owned 0711 directory
 * where the file belongs to us with mode 0400.
 */
final class HostReq {
    static final String OUT = HostLink.KFB + "wa/";
    private static final SecureRandom RND = new SecureRandom();

    private HostReq() { }

    /**
     * 私有目录用不了（installd 没给 VeraHome 建数据目录：主人和 uid 对不上，logcat 里 “Failed to ensure …/files: EACCES”）：
     * 所有要写文件的请求都会失败。提示用户重启 VeraDroid（宿主开机前会把目录交还给正确的 uid），不要说成“系统服务未响应”。
     */
    static volatile boolean dirBroken;
    static final String BROKEN_MSG = "VeraHome 的数据目录不可用，请求发不出去。在 设置 › 设备与更新 里重启系统（或回到 Kindle 再进来），开机时会自动修复。";

    /** Runs one request; returns the raw answer, or null on timeout. Line 1 = "verb [arg]", line 2 = optional data. */
    static byte[] run(Context c, String verb, String arg, String data, long timeoutMs) {
        File dir = new File(c.getFilesDir(), "hostreq");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) { dirBroken = true; return null; }
        dirBroken = false;
        try { android.system.Os.chmod(dir.getPath(), 0700); } catch (Throwable ignored) { }
        byte[] b = new byte[16];
        RND.nextBytes(b);
        String id = hex(b);
        File tmp = new File(dir, id + ".tmp"), req = new File(dir, id + ".req");
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            String body = verb + (arg == null || arg.length() == 0 ? "" : " " + arg) + "\n" + (data == null ? "" : data) + "\n";
            o.write(body.getBytes("UTF-8"));
            o.close();
            if (!tmp.renameTo(req)) { tmp.delete(); return null; }
        } catch (Exception e) { tmp.delete(); return null; }
        HostLink.cmd("wa " + id);
        File out = new File(OUT + id + ".out");
        long until = android.os.SystemClock.uptimeMillis() + timeoutMs;
        while (android.os.SystemClock.uptimeMillis() < until) {
            if (out.isFile()) {
                try { return read(out, 16 << 20); } catch (Exception e) { return null; }
            }
            try { Thread.sleep(120); } catch (InterruptedException e) { break; }
        }
        req.delete();   // host never picked it up (not running / frozen): leave nothing behind
        return null;
    }

    /** Sends one request without waiting for an answer (verbs that write no result, e.g. ctlack). */
    static boolean fire(Context c, String verb, String arg) { return fire(c, verb, arg, null); }

    /** As above with a data line (install: "path sha256"). */
    static boolean fire(Context c, String verb, String arg, String data) {
        return fireWithId(c, verb, arg, data) != null;
    }

    interface OnSent { void onSent(String id); }

    /** Sends one request without waiting; returns the 32-char hex request id, or null on failure. */
    static String fireWithId(Context c, String verb, String arg, String data) {
        return fireWithId(c, verb, arg, data, null);
    }

    /** Sends one request without waiting; calls onSent after ctl/cmd write succeeds. */
    static String fireWithId(Context c, String verb, String arg, String data, final OnSent onSent) {
        return fireWithId(c, verb, arg, data, onSent, null);
    }

    /** Sends one request without waiting; calls onSent on ctl/cmd success or onFail on ctl/cmd failure. */
    static String fireWithId(Context c, String verb, String arg, String data, final OnSent onSent, final Runnable onFail) {
        if (c == null) {
            android.util.Log.e("HostReq", "fireWithId(" + verb + "): null context");
            return null;
        }
        File dir = new File(c.getFilesDir(), "hostreq");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            android.util.Log.e("HostReq", "fireWithId(" + verb + "): mkdirs failed: " + dir);
            dirBroken = true;
            return null;
        }
        dirBroken = false;
        try { android.system.Os.chmod(dir.getPath(), 0700); } catch (Throwable ignored) { }
        // requests the host never picked up (it was not running): drop them after 10 minutes
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.lastModified() < System.currentTimeMillis() - 600000L) f.delete();
        byte[] b = new byte[16];
        RND.nextBytes(b);
        final String id = hex(b);
        File tmp = new File(dir, id + ".tmp"), req = new File(dir, id + ".req");
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            o.write((verb + (arg == null || arg.length() == 0 ? "" : " " + arg) + "\n" + (data == null ? "" : data) + "\n").getBytes("UTF-8"));
            o.close();
            if (!tmp.renameTo(req)) {
                android.util.Log.e("HostReq", "fireWithId(" + verb + "): renameTo failed: " + req);
                tmp.delete();
                return null;
            }
        } catch (Exception e) {
            android.util.Log.e("HostReq", "fireWithId(" + verb + "): write failed", e);
            tmp.delete();
            return null;
        }
        HostLink.cmdRaw("wa " + id, verb, onSent == null ? null : new Runnable() {
            @Override public void run() { onSent.onSent(id); }
        }, onFail);
        return id;
    }

    static Map<String, String> kv(byte[] raw) {
        Map<String, String> m = new HashMap<String, String>();
        if (raw == null) return m;
        try {
            for (String line : new String(raw, "UTF-8").split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (Exception ignored) { }
        return m;
    }

    static byte[] read(File f, int max) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > max) break; }
            return bo.toByteArray();
        } finally { in.close(); }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }
}
