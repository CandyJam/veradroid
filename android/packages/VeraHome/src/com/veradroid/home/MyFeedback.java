// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * 反馈闭环：在“问题反馈”里提交的话，服务器建成一条正式反馈（编号 FB-n），并给一个只有这台设备知道的 key。
 * 这里记住编号和 key（最多 20 条），“我的反馈”里看处理进度；桌面回到前台时（最多 6 小时一次）查一下，
 * 有刚修好的就弹一次提示，说在哪个版本修好的。只发编号和 key，不发别的。
 * R13：每条下面有“补充这条”，写的话（可附一份新的诊断日志）凭同一个 key 追加到原编号，不再新开一条；
 * 补充过几次、最近一次什么时候记在本机（myfb_add），列表里显示“已补充”。
 */
final class MyFeedback {
    private MyFeedback() { }

    private static final String PREF = "myfb", TOLD = "myfb_told", LAST = "myfb_last", ADDED = "myfb_add";
    static final int APPEND_MAX = 500;

    static final class Item {
        int id, appends; String status = "", statusText = "", title = "", version = "", note = "";
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("home", Context.MODE_PRIVATE); }

    /** 上传结果里有 fb / fbkey 时调用 */
    static void remember(Context c, String id, String key) {
        if (id == null || key == null || !id.matches("[0-9]{1,9}") || !key.matches("[A-Za-z0-9_-]{8,64}")) return;
        List<String> l = new ArrayList<String>();
        l.add(id + ":" + key);
        for (String s : prefs(c).getString(PREF, "").split(",")) if (s.length() > 0 && !s.startsWith(id + ":") && l.size() < 20) l.add(s);
        prefs(c).edit().putString(PREF, join(l)).apply();
    }

    static boolean any(Context c) { return prefs(c).getString(PREF, "").length() > 0; }

    /** 这条反馈的查询 key（没有就是 null） */
    static String keyOf(Context c, int id) {
        for (String s : prefs(c).getString(PREF, "").split(",")) {
            int i = s.indexOf(':');
            if (i > 0 && s.substring(0, i).equals(String.valueOf(id))) {
                String k = s.substring(i + 1);
                return k.matches("[A-Za-z0-9_-]{8,64}") ? k : null;
            }
        }
        return null;
    }

    /** 本机记的补充次数和最近一次的时间（秒）：{次数, 时间}；没补充过是 {0, 0} */
    static long[] added(Context c, int id) {
        for (String s : prefs(c).getString(ADDED, "").split(",")) {
            String[] f = s.split(":");
            if (f.length == 3 && f[0].equals(String.valueOf(id))) {
                try { return new long[] { Long.parseLong(f[1]), Long.parseLong(f[2]) }; } catch (NumberFormatException ignored) { }
            }
        }
        return new long[] { 0, 0 };
    }

    /** 补充成功后记一下（count 是服务器回的总次数，和本机记的取大的） */
    static void recordAdded(Context c, int id, int count) {
        long n = Math.max(added(c, id)[0] + 1, count);
        List<String> l = new ArrayList<String>();
        l.add(id + ":" + n + ":" + (System.currentTimeMillis() / 1000));
        for (String s : prefs(c).getString(ADDED, "").split(",")) if (s.length() > 0 && !s.startsWith(id + ":") && l.size() < 20) l.add(s);
        prefs(c).edit().putString(ADDED, join(l)).apply();
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0 && bo.size() < 256 * 1024) bo.write(b, 0, n);
        return bo.toString("UTF-8");
    }

    /** 联网追加一条补充（在后台线程里调）：成功返回服务器上的补充总次数，失败抛出带原因的异常 */
    static int postAppend(Context c, int id, String text, String diag) throws Exception {
        String key = keyOf(c, id);
        if (key == null) throw new Exception("这台 Kindle 上没有这条反馈的查询码");
        JSONObject o = new JSONObject();
        o.put("key", key);
        o.put("text", text);
        if (diag != null && diag.length() > 0) o.put("diag", diag);
        byte[] body = o.toString().getBytes("UTF-8");
        HttpURLConnection h = (HttpURLConnection) new URL(base() + "/api/feedback/" + id + "/append").openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(20000);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setFixedLengthStreamingMode(body.length);
        h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        h.setRequestProperty("User-Agent", "VeraDroid/MyFeedback");
        InputStream in = null;
        try {
            java.io.OutputStream os = h.getOutputStream();
            os.write(body);
            os.close();
            int code = h.getResponseCode();
            in = code < 400 ? h.getInputStream() : h.getErrorStream();
            JSONObject r = null;
            try { r = new JSONObject(in == null ? "" : readAll(in)); } catch (Exception ignored) { }
            if (code == 200 && r != null && r.optBoolean("ok")) return r.optInt("count", 0);
            String err = r == null ? "" : r.optString("error", "");
            throw new Exception(err.length() > 0 ? err : "HTTP " + code);
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
            h.disconnect();
        }
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        return sb.toString();
    }

    static String base() {
        try {
            String b = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, "debug.vd.updatebase", "");
            if (b != null && b.matches("https?://[A-Za-z0-9.:-]+")) return b;
        } catch (Throwable ignored) { }
        return "https://veradroid.wenjin.jp";
    }

    /** 联网查（在后台线程里调） */
    static List<Item> fetch(Context c) throws Exception {
        String q = prefs(c).getString(PREF, "");
        List<Item> out = new ArrayList<Item>();
        if (q.length() == 0) return out;
        HttpURLConnection h = (HttpURLConnection) new URL(base() + "/api/feedback/status?q=" + java.net.URLEncoder.encode(q, "UTF-8")).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "VeraDroid/MyFeedback");
        InputStream in = null;
        try {
            int code = h.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            in = h.getInputStream();
            JSONArray a = new JSONObject(readAll(in)).optJSONArray("items");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.id = o.optInt("id");
                it.status = o.optString("status", "");
                it.statusText = o.optString("status_text", it.status);
                it.title = o.optString("title", "");
                it.version = o.optString("fixed_version", "");
                it.note = o.optString("note", "");
                it.appends = o.optInt("appends", 0);   // 服务器回了补充次数就用（旧服务器没有这个字段）
                out.add(it);
            }
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
            h.disconnect();
        }
        return out;
    }

    private static String line(Item it) {
        StringBuilder sb = new StringBuilder("FB-" + it.id + " · " + it.statusText);
        if ("fixed".equals(it.status) && it.version.length() > 0) sb.append("（").append(it.version).append("）");
        if (it.title.length() > 0) sb.append("\n").append(it.title);
        if (it.note.length() > 0) sb.append("\n回复：").append(it.note);
        return sb.toString();
    }

    /** 列表里的“已补充 N 次（最近 12-17 10:20）”；没补充过是 null */
    private static String addedLine(Context c, Item it) {
        long[] ad = added(c, it.id);
        long n = Math.max(ad[0], it.appends);
        if (n <= 0) return null;
        String s = "已补充 " + n + " 次";
        if (ad[1] > 0) s += "（最近 " + new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date(ad[1] * 1000)) + "）";
        return s;
    }

    /** 设置里的“我的反馈” */
    static void show(final HomeActivity a) {
        if (!any(a)) {
            new VeraDialog.Builder(a).title("我的反馈").message("这台 Kindle 还没有提交过反馈。在“问题反馈”里写几句并提交后，这里能看到处理进度。")
                .positive("知道了", null).show();
            return;
        }
        VeraToast.show(a, "正在查询反馈进度…");
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                List<Item> l = null;
                String msg = null;
                try {
                    l = fetch(a);
                    if (l.isEmpty()) msg = "没有查到记录（可能已被清理）。";
                } catch (Exception e) {
                    msg = "查询失败：" + (e.getMessage() == null ? "没有网络？" : e.getMessage()) + "\n联网后再试一次。";
                }
                final String m = msg;
                final List<Item> items = l;
                h.post(new Runnable() { @Override public void run() {
                    if (a.isFinishing()) return;
                    if (m != null) { new VeraDialog.Builder(a).title("我的反馈").message(m).positive("知道了", null).show(); return; }
                    showList(a, items);
                } });
            }
        }, "myfb").start();
    }

    /** 每条一段：编号、进度、回复，下面“补充这条” */
    private static void showList(final HomeActivity a, List<Item> items) {
        final Dialog[] dlg = new Dialog[1];
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        boolean first = true;
        for (final Item it : items) {
            if (!first) list.addView(Ui.rule(a, 1, Color.BLACK), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            first = false;
            LinearLayout one = new LinearLayout(a);
            one.setOrientation(LinearLayout.VERTICAL);
            one.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
            TextView t = Ui.text(a, line(it), 16, false);
            t.setLineSpacing(0, 1.15f);
            one.addView(t);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(a, 6), 0, 0);
            String ad = addedLine(a, it);
            TextView at = Ui.text(a, ad == null ? "" : ad, 14, false);
            row.addView(at, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (keyOf(a, it.id) != null) {
                row.addView(Ui.button(a, "补充这条", 15, false, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (dlg[0] != null) dlg[0].dismiss();
                        appendDialog(a, it.id);
                    }
                }));
            }
            one.addView(row);
            list.addView(one);
        }
        TextView tip = Ui.text(a, "有新情况就点“补充这条”，会并进原来的编号，开发者一起看，不用再新开一条反馈。", 14, false);
        tip.setPadding(0, Ui.dp(a, 8), 0, 0);
        list.addView(tip);
        dlg[0] = new VeraDialog.Builder(a).title("我的反馈").view(list).positive("知道了", null).show();
    }

    /** “补充这条”：写一段话，可选附一份新的诊断日志 */
    static void appendDialog(final HomeActivity a, final int id) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText input = Ui.editText(a);
        input.setHint(L.t("例如：更新到新版本后还是会这样；或者：只有打开某本书时才出现"));
        input.setHintTextColor(Color.BLACK);
        input.setTextColor(Color.BLACK);
        input.setMinLines(3);
        input.setMaxLines(5);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setTextSize(18);
        input.setTypeface(Fonts.typeface(a));
        input.setBackground(Ui.frame(a, false));
        input.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        input.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(APPEND_MAX) });
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final boolean[] diag = { false };
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(a, 12), 0, 0);
        row.addView(Ui.text(a, "附上新的诊断日志（要一两分钟，日志里可能有打开过的网址和书名）", 15, false),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(Ui.switchView(a, false, new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { diag[0] = on; }
        }));
        box.addView(row);
        new VeraDialog.Builder(a).title("补充 FB-" + id)
            .message("最多 " + APPEND_MAX + " 字。会并进 FB-" + id + "，不会新开编号。")
            .view(box).negative("取消", null)
            .positive("提交", new Runnable() {
                @Override public void run() {
                    String t = input.getText().toString().trim();
                    if (t.length() < 2) { VeraToast.show(a, "没有填写内容，未提交"); return; }
                    if (diag[0]) uploadThenAppend(a, id, t);
                    else send(a, id, t, null, null);
                }
            }).show();
    }

    private static final String UPLOAD_RESULT = "diag.upload.result";

    /** 先让宿主保存并上传一份诊断（不带反馈文字，不会新建编号），拿到服务器上的文件名再补充 */
    private static void uploadThenAppend(final HomeActivity a, final int id, final String text) {
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] done = { false };
        final CtlWatch.Listener[] w = new CtlWatch.Listener[1];
        final Runnable finish = new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                CtlWatch.remove(w[0]);
                java.util.Map<String, String> m = HostLink.kv(HostLink.CTL + UPLOAD_RESULT);
                String file = m.get("id");
                if ("1".equals(m.get("ok")) && file != null && file.length() > 0) send(a, id, text, file, null);
                else {
                    String err = m.get("error");
                    send(a, id, text, null, "日志没有传上去（" + (err == null || err.length() == 0 ? "等了 6 分钟没有结果" : err) + "），只补充了文字。");
                }
            }
        };
        w[0] = new CtlWatch.Listener() {
            @Override public void onCtl(String name) { if (UPLOAD_RESULT.equals(name)) h.post(finish); }
        };
        new File(HostLink.CTL + UPLOAD_RESULT).delete();
        CtlWatch.add(w[0]);
        h.postDelayed(finish, 360000);
        HostLink.cmd("diag-upload");
        VeraToast.show(a, "正在收集日志并上传，大约一两分钟…");
    }

    /** 后台提交，结果弹框告诉用户；note 是附加说明（日志没传上去之类） */
    private static void send(final HomeActivity a, final int id, final String text, final String diag, final String note) {
        if (diag == null) VeraToast.show(a, "正在提交补充…");
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                String title, msg;
                try {
                    int n = postAppend(a, id, text, diag);
                    recordAdded(a, id, n);
                    title = "已补充到 FB-" + id;
                    msg = (diag != null ? "文字和新的诊断日志" : "这段话") + "已经并进 FB-" + id + "，开发者会和原来的反馈一起看。"
                        + (note != null ? "\n" + note : "");
                } catch (Exception e) {
                    title = "补充没有提交成功";
                    msg = (e.getMessage() == null ? "没有网络？" : e.getMessage()) + "\n联网后在 设置 › 我的反馈 里再试一次。";
                }
                final String tt = title, m = msg;
                h.post(new Runnable() { @Override public void run() {
                    if (!a.isFinishing()) new VeraDialog.Builder(a).title(tt).message(m).positive("知道了", null).show();
                } });
            }
        }, "myfb-add").start();
    }

    /** 桌面回到前台时：最多 6 小时查一次，有新修好的弹一次 */
    static void checkFixed(final HomeActivity a) {
        if (!any(a)) return;
        long now = System.currentTimeMillis(), last = prefs(a).getLong(LAST, 0);
        if (now - last < 6 * 3600 * 1000L && now >= last) return;
        prefs(a).edit().putLong(LAST, now).apply();
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                List<Item> l;
                try { l = fetch(a); } catch (Exception e) { return; }
                String told = "," + prefs(a).getString(TOLD, "") + ",";
                final List<Item> fresh = new ArrayList<Item>();
                StringBuilder nt = new StringBuilder(prefs(a).getString(TOLD, ""));
                for (Item it : l) {
                    if (!"fixed".equals(it.status) || told.contains("," + it.id + ",")) continue;
                    fresh.add(it);
                    if (nt.length() > 0) nt.append(',');
                    nt.append(it.id);
                }
                if (fresh.isEmpty()) return;
                prefs(a).edit().putString(TOLD, nt.toString()).apply();
                h.post(new Runnable() { @Override public void run() {
                    if (a.isFinishing()) return;
                    StringBuilder sb = new StringBuilder();
                    for (Item it : fresh) { if (sb.length() > 0) sb.append("\n\n"); sb.append(line(it)); }
                    String cur = SysUpdate.current();
                    sb.append("\n\n").append(cur != null ? "当前系统版本 " + cur + "。" : "").append("比修复版本旧的话，到 设置 › 系统更新 更新就行。");
                    new VeraDialog.Builder(a).title("你反馈的问题已修复").message(sb.toString()).positive("知道了", null).show();
                } });
            }
        }, "myfb-check").start();
    }
}
