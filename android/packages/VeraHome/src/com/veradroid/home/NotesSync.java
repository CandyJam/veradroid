package com.veradroid.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * 划线同步（功能清单 N4）：书库阅读器里存下的划线 / 笔记，同时发到用户自己的 flomo（API 链接）和 / 或 Readwise（Access Token）。
 * 地址和 token 只存在这台机器上（prefs "home"），不经过官网。每条划线按 id 记一次“已发”，失败的下次保存时再试；
 * 改了笔记内容会按新内容再发一次（flomo 是新的一条，Readwise 按“书名 + 原文”自己合并）。
 */
final class NotesSync {
    static final String FLOMO_KEY = "notes_flomo";
    static final String READWISE_KEY = "notes_readwise";
    private static final String SENT_PREFS = "notes_sync";
    private static final String TAG = "VeraHomeNotes";

    private NotesSync() { }

    static boolean configured(Context c) {
        SharedPreferences p = Store.prefs(c, "home");
        return p.getString(FLOMO_KEY, "").length() > 0 || p.getString(READWISE_KEY, "").length() > 0;
    }

    /** 读者刚保存了这本书的笔记：在后台把还没发过的发出去。 */
    static void push(final Context ctx, final String title, final List<BookNotes.Entry> entries) {
        if (!configured(ctx) || entries == null || entries.isEmpty()) return;
        final Context app = ctx.getApplicationContext();
        final java.util.ArrayList<BookNotes.Entry> copy = new java.util.ArrayList<BookNotes.Entry>(entries);
        new Thread(new Runnable() {
            @Override public void run() {
                try { pushNow(app, title, copy); } catch (Throwable t) { Log.w(TAG, "sync: " + t); }
            }
        }, "notes-sync").start();
    }

    /** 同步结果（设置页“测试”用）：返回 null 表示成功，否则是给人看的原因。 */
    static synchronized String pushNow(Context ctx, String title, List<BookNotes.Entry> entries) {
        SharedPreferences p = Store.prefs(ctx, "home");
        SharedPreferences sent = ctx.getSharedPreferences(SENT_PREFS, Context.MODE_PRIVATE);
        String flomo = p.getString(FLOMO_KEY, "").trim();
        String rw = p.getString(READWISE_KEY, "").trim();
        String err = null;
        String book = title == null || title.length() == 0 ? "未命名" : title;
        JSONArray rwBatch = new JSONArray();
        Set<String> rwKeys = new HashSet<String>();
        for (BookNotes.Entry e : entries) {
            String sig = sig(book, e);
            if (flomo.length() > 0 && !sent.getBoolean("f:" + sig, false)) {
                String r = flomo(flomo, book, e);
                if (r == null) sent.edit().putBoolean("f:" + sig, true).apply(); else err = "flomo：" + r;
            }
            if (rw.length() > 0 && !sent.getBoolean("r:" + sig, false)) {
                try {
                    JSONObject h = new JSONObject();
                    h.put("text", e.text.length() > 8000 ? e.text.substring(0, 8000) : e.text);
                    h.put("title", book);
                    h.put("source_type", "veradroid");
                    h.put("category", "books");
                    if (e.hasNote()) h.put("note", e.note);
                    if (e.createdAt > 0) h.put("highlighted_at", iso(e.createdAt));
                    h.put("location", e.chapter + 1);
                    h.put("location_type", "order");
                    rwBatch.put(h);
                    rwKeys.add("r:" + sig);
                } catch (Exception ignored) { }
            }
        }
        if (rwBatch.length() > 0) {
            String r = readwise(rw, rwBatch);
            if (r == null) {
                SharedPreferences.Editor ed = sent.edit();
                for (String k : rwKeys) ed.putBoolean(k, true);
                ed.apply();
            } else err = (err == null ? "" : err + "；") + "Readwise：" + r;
        }
        return err;
    }

    /** 同一条划线：书名 + 位置 + 笔记内容（改了笔记算新的一条）。 */
    private static String sig(String book, BookNotes.Entry e) {
        return Integer.toHexString((book + "|" + e.id + "|" + e.note).hashCode());
    }

    private static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    private static String flomo(String url, String book, BookNotes.Entry e) {
        if (!url.matches("(?i)https://flomoapp\\.com/iwh/.+")) return "API 链接不对（在 flomo 网页版 › 设置 › API 里复制，形如 https://flomoapp.com/iwh/…）";
        StringBuilder sb = new StringBuilder();
        sb.append(e.text.trim());
        if (e.hasNote()) sb.append("\n\n").append(e.note.trim());
        sb.append("\n\n——《").append(book).append("》 #读书笔记");
        try {
            JSONObject o = new JSONObject();
            o.put("content", sb.toString());
            int code = post(url, null, o.toString());
            if (code >= 200 && code < 300) return null;
            if (code == 401 || code == 403 || code == 404) return "API 链接无效（HTTP " + code + "）";
            return "HTTP " + code;
        } catch (Exception ex) { return why(ex); }
    }

    private static String readwise(String token, JSONArray batch) {
        try {
            JSONObject o = new JSONObject();
            o.put("highlights", batch);
            int code = post("https://readwise.io/api/v2/highlights/", "Token " + token, o.toString());
            if (code >= 200 && code < 300) return null;
            if (code == 401 || code == 403) return "Token 不对（在 readwise.io/access_token 复制）";
            return "HTTP " + code;
        } catch (Exception ex) { return why(ex); }
    }

    private static String why(Exception ex) {
        if (ex instanceof java.net.UnknownHostException) return "连不上网";
        if (ex instanceof java.net.SocketTimeoutException) return "等太久没有回应";
        if (ex instanceof javax.net.ssl.SSLException) return "https 连接失败（检查日期时间是否正确）";
        String m = ex.getMessage();
        return m == null ? ex.getClass().getSimpleName() : m;
    }

    private static int post(String url, String auth, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("User-Agent", "VeraDroid-Notes/1");
            if (auth != null) c.setRequestProperty("Authorization", auth);
            byte[] b = json.getBytes("UTF-8");
            c.setFixedLengthStreamingMode(b.length);
            OutputStream os = c.getOutputStream();
            try { os.write(b); } finally { os.close(); }
            int code = c.getResponseCode();
            try {
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) { byte[] buf = new byte[1024]; while (in.read(buf) > 0) { } in.close(); }
            } catch (Exception ignored) { }
            return code;
        } finally { c.disconnect(); }
    }
}
