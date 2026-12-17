package com.veradroid.home;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 设置云备份 / 换机迁移（功能清单第 10 项）：把桌面和阅读器的设置（home / reader 两份 prefs）备份到同一账号，
 * 重装或换机后在“设置 › 设置备份与恢复”里选一份恢复。已绑定账号的设备每天自动备份一次。
 *
 * 不备份：账号令牌、设备 ID、同步 / 统计状态、天气缓存、提醒记录这类本机状态；带路径的键（某本书的进度、本机图片）；
 * 锁屏密码和儿童模式（另存在 lock / kids，本来就不在这两份里）。恢复时只写这两份里的键，然后重开桌面。
 */
final class SettingsSync {
    private SettingsSync() { }

    static final String[] FILES = { "home", "reader" };
    private static final String[] SKIP_PREFIX = { "__", "device_", "inbox_", "la_", "last_", "sync.", "o.", "read.", "t_", "crash_",
        "update_", "sysupdate_", "wx_at", "wx_try", "x.last", "rot_last", "was_safe", "unlocked_", "auto_saver.at", "auto_saver.prev",
        "cfg_sync_at", "bgimg", "store_", "remind_", "feedback_" };
    private static final long DAY = 24 * 3600 * 1000L;

    static boolean keep(String k, Object v) {
        if (k == null || k.indexOf('/') >= 0 || v == null) return false;
        for (String p : SKIP_PREFIX) if (k.startsWith(p)) return false;
        if (v instanceof String && ((String) v).length() > 4096) return false;
        return v instanceof String || v instanceof Integer || v instanceof Long || v instanceof Boolean || v instanceof Float || v instanceof java.util.Set;
    }

    /** {"home": {key: ["s"|"i"|"l"|"b"|"f"|"set", value]}, ...} */
    static JSONObject snapshot(Context c) throws Exception {
        JSONObject all = new JSONObject();
        for (String f : FILES) {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, ?> e : Store.prefs(c, f).getAll().entrySet()) {
                Object v = e.getValue();
                if (!keep(e.getKey(), v)) continue;
                JSONArray a = new JSONArray();
                if (v instanceof String) { a.put("s"); a.put(v); }
                else if (v instanceof Integer) { a.put("i"); a.put(v); }
                else if (v instanceof Long) { a.put("l"); a.put(v); }
                else if (v instanceof Boolean) { a.put("b"); a.put(v); }
                else if (v instanceof Float) { a.put("f"); a.put(((Float) v).doubleValue()); }
                else { JSONArray s = new JSONArray(); for (Object x : (java.util.Set<?>) v) s.put(String.valueOf(x)); a.put("set"); a.put(s); }
                o.put(e.getKey(), a);
            }
            all.put(f, o);
        }
        return all;
    }

    /** 写回（只写快照里有、而且本来就允许备份的键）。返回写了几个。 */
    static int apply(Context c, JSONObject all) throws Exception {
        int n = 0;
        for (String f : FILES) {
            JSONObject o = all.optJSONObject(f);
            if (o == null) continue;
            SharedPreferences.Editor ed = Store.prefs(c, f).edit();
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONArray a = o.optJSONArray(k);
                if (a == null || a.length() != 2) continue;
                String t = a.optString(0);
                Object probe = "s".equals(t) ? a.optString(1) : "set".equals(t) ? new java.util.HashSet<String>() : Boolean.TRUE;
                if (!keep(k, probe)) continue;
                if ("s".equals(t)) ed.putString(k, a.optString(1));
                else if ("i".equals(t)) ed.putInt(k, a.optInt(1));
                else if ("l".equals(t)) ed.putLong(k, a.optLong(1));
                else if ("b".equals(t)) ed.putBoolean(k, a.optBoolean(1));
                else if ("f".equals(t)) ed.putFloat(k, (float) a.optDouble(1));
                else if ("set".equals(t)) {
                    JSONArray s = a.optJSONArray(1);
                    java.util.Set<String> set = new java.util.HashSet<String>();
                    for (int i = 0; s != null && i < s.length(); i++) set.add(s.optString(i));
                    ed.putStringSet(k, set);
                } else continue;
                n++;
            }
            ed.commit();
        }
        return n;
    }

    // ---------------------------------------------------------------- 网络

    private static JSONObject post(String path, JSONObject req) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(StoreNet.base() + path).openConnection();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        int code;
        try {
            h.setRequestMethod("POST"); h.setDoOutput(true);
            h.setConnectTimeout(12000); h.setReadTimeout(20000);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            h.setRequestProperty("User-Agent", "VeraDroid/SettingsSync");
            byte[] body = req.toString().getBytes("UTF-8");
            h.setFixedLengthStreamingMode(body.length);
            java.io.OutputStream os = h.getOutputStream();
            try { os.write(body); } finally { os.close(); }
            code = h.getResponseCode();
            java.io.InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in != null) try { byte[] buf = new byte[8192]; int r; while ((r = in.read(buf)) > 0) bo.write(buf, 0, r); } finally { in.close(); }
        } finally { h.disconnect(); }
        if (code == 404) throw new Exception("服务器还不支持设置备份");
        JSONObject resp;
        try { resp = new JSONObject(bo.toString("UTF-8")); } catch (Exception e) { throw new Exception("服务器返回 " + code); }
        if (code >= 400 || !resp.optBoolean("ok", false)) throw new Exception(resp.optString("error", "服务器返回 " + code));
        return resp;
    }

    private static JSONObject auth(Context c) throws Exception {
        String token = Token.get(c);
        if (token.length() == 0) throw new Exception("这台 Kindle 还没绑定官网账号（商店里下载任意应用时扫码绑定）");
        JSONObject r = new JSONObject();
        r.put("device_id", Update.deviceId(c));
        r.put("token", token);
        return r;
    }

    static boolean bound(Context c) { return Token.get(c).length() > 0; }

    /** 备份本机（阻塞）。 */
    static void backupBlocking(Context c) throws Exception {
        JSONObject r = auth(c);
        r.put("label", android.os.Build.MODEL == null ? "Kindle" : android.os.Build.MODEL);
        try { r.put("version", "桌面 " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode); } catch (Throwable ignored) { }
        r.put("data", snapshot(c));
        post("/api/settings/backup", r);
        Store.prefs(c, "home").edit().putLong("cfg_sync_at", System.currentTimeMillis()).apply();
    }

    static final class Item { String deviceId, label, updated, version; boolean self; int size; }

    static List<Item> listBlocking(Context c) throws Exception {
        JSONObject resp = post("/api/settings/list", auth(c));
        List<Item> out = new ArrayList<Item>();
        JSONArray a = resp.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Item it = new Item();
            it.deviceId = o.optString("device_id"); it.label = o.optString("label", "Kindle"); it.updated = o.optString("updated_at", "");
            it.version = o.optString("version", ""); it.self = o.optBoolean("self"); it.size = o.optInt("size");
            out.add(it);
        }
        return out;
    }

    static int restoreBlocking(Context c, String fromDevice) throws Exception {
        JSONObject r = auth(c);
        r.put("from", fromDevice);
        JSONObject resp = post("/api/settings/get", r);
        JSONObject data = resp.optJSONObject("data");
        if (data == null) throw new Exception("这份备份是空的");
        return apply(c, data);
    }

    /** 已绑定的设备每天自动备份一次（桌面回到前台时调；后台线程）。 */
    static void maybeAuto(final Context c) {
        final Context app = c.getApplicationContext();
        if (!bound(app) || !Store.prefs(app, "home").getBoolean("cfg_sync", true)) return;
        if (System.currentTimeMillis() - Store.prefs(app, "home").getLong("cfg_sync_at", 0) < DAY) return;
        Store.prefs(app, "home").edit().putLong("cfg_sync_at", System.currentTimeMillis() - DAY + 3600000L).apply();   // 失败了一小时后再试
        new Thread(new Runnable() { @Override public void run() {
            Ui.lowPriority();
            try { backupBlocking(app); } catch (Throwable t) { android.util.Log.w("SettingsSync", "auto backup: " + t.getMessage()); }
        } }, "cfg-sync").start();
    }

    /** 选一份备份恢复的对话框（设置页的入口调）。 */
    static void showDialog(final android.app.Activity a) {
        if (!bound(a)) { VeraToast.show(a, "还没绑定官网账号：先在 设置 › 系统 › 绑定账号 里绑定"); return; }
        final long at = Store.prefs(a, "home").getLong("cfg_sync_at", 0);
        final boolean auto = Store.prefs(a, "home").getBoolean("cfg_sync", true);
        String[] items = { "立即备份本机设置", "从备份恢复…", auto ? "每天自动备份：开（点一下关）" : "每天自动备份：关（点一下开）" };
        new VeraDialog.Builder(a).title("设置备份与恢复")
            .message("备份桌面、首页卡片、阅读器和每个应用的显示设置；不含账号、锁屏密码、儿童模式和书的阅读进度。" + (at > 0 ? "\n上次备份：" + android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", at) : ""))
            .items(items, new VeraDialog.OnPick() { @Override public void onPick(int i) {
                if (i == 0) run(a, "正在备份…", new Job() { @Override public String run() throws Exception { backupBlocking(a); return "已备份到官网账号"; } });
                else if (i == 1) pick(a);
                else { Store.prefs(a, "home").edit().putBoolean("cfg_sync", !auto).apply(); VeraToast.show(a, auto ? "每天自动备份已关" : "每天自动备份已开"); }
            } }).negative("关闭", null).show();
    }

    private interface Job { String run() throws Exception; }

    private static void run(final android.app.Activity a, String busy, final Job job) {
        VeraToast.show(a, busy);
        new Thread(new Runnable() { @Override public void run() {
            String m;
            try { m = job.run(); } catch (Throwable t) { m = "没成功：" + t.getMessage(); }
            final String msg = m;
            a.runOnUiThread(new Runnable() { @Override public void run() { if (!a.isFinishing()) VeraToast.show(a, msg); } });
        } }, "cfg-sync-ui").start();
    }

    private static void pick(final android.app.Activity a) {
        new Thread(new Runnable() { @Override public void run() {
            List<Item> l = null; String err = null;
            try { l = listBlocking(a); } catch (Throwable t) { err = t.getMessage(); }
            final List<Item> list = l; final String e = err;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                if (a.isFinishing()) return;
                if (list == null) { VeraToast.show(a, "没拿到备份列表：" + e); return; }
                if (list.isEmpty()) { VeraToast.show(a, "这个账号还没有备份"); return; }
                final String[] names = new String[list.size()];
                for (int i = 0; i < names.length; i++) {
                    Item it = list.get(i);
                    names[i] = (it.self ? "本机 · " : "") + it.label + " · " + it.updated.replace('T', ' ').substring(0, Math.min(16, it.updated.length())) + (it.version.length() > 0 ? " · " + it.version : "");
                }
                new VeraDialog.Builder(a).title("从哪份备份恢复").items(names, new VeraDialog.OnPick() { @Override public void onPick(final int i) {
                    new VeraDialog.Builder(a).title("恢复设置").message("用“" + names[i] + "”的设置覆盖这台 Kindle 的桌面和阅读器设置？恢复后桌面会重新打开。")
                        .positive("恢复", new Runnable() { @Override public void run() {
                            new Thread(new Runnable() { @Override public void run() {
                                String m; boolean ok = false;
                                try { int n = restoreBlocking(a, list.get(i).deviceId); m = "已恢复 " + n + " 项设置，桌面马上重新打开"; ok = true; }
                                catch (Throwable t) { m = "没恢复成功：" + t.getMessage(); }
                                final String msg = m; final boolean done = ok;
                                a.runOnUiThread(new Runnable() { @Override public void run() {
                                    VeraToast.show(a, msg);
                                    if (done) new android.os.Handler().postDelayed(new Runnable() { @Override public void run() { android.os.Process.killProcess(android.os.Process.myPid()); } }, 1500);
                                } });
                            } }, "cfg-restore").start();
                        } }).negative("取消", null).show();
                } }).negative("取消", null).show();
            } });
        } }, "cfg-list").start();
    }
}
