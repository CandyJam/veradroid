package com.veradroid.home;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Map;

/**
 * 阅读进度交换（docs/progress-sync.md）：Kindle 书库 documents/.vdsync/ 下，手机管理 / 电脑管理工具经数据线读写。
 * progress.json 由这里写（外部只读），inbox/*.json 由外部写，打开书时这里读并用掉。
 */
final class ProgressSync {
    private ProgressSync() { }

    static final File DIR = new File("/data/media/0/KindleLibrary/.vdsync");
    private static final long MAX_BYTES = 1024 * 1024;
    private static final long SKEW_MS = 10 * 60 * 1000L;

    /** s<字节数>-<前 64 KiB 的 SHA-1 前 16 位>；按 文件大小+修改时间 缓存在阅读器偏好里。 */
    static String key(SharedPreferences p, String path) {
        File f = new File(path);
        if (!f.isFile()) return null;
        String stamp = f.length() + "/" + f.lastModified();
        String cached = p.getString("k:" + path, null);
        if (cached != null && stamp.equals(p.getString("km:" + path, null))) return cached;
        String k = computeKey(f);
        if (k != null) p.edit().putString("k:" + path, k).putString("km:" + path, stamp).apply();
        return k;
    }

    static String computeKey(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] b = new byte[8192];
            int left = 65536, n;
            while (left > 0 && (n = in.read(b, 0, Math.min(b.length, left))) > 0) { md.update(b, 0, n); left -= n; }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder("s").append(f.length()).append('-');
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    /** 把阅读器偏好里所有读过的书写进 progress.json（后台线程调）。 */
    static void export(SharedPreferences p, String device) {
        try {
            File lib = DIR.getParentFile();
            if (lib == null || !lib.isDirectory()) return;     // 书库没挂进来（返回 Kindle 时等）
            JSONArray books = new JSONArray();
            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                String k = e.getKey();
                if (!k.startsWith("r:") || !(e.getValue() instanceof Long)) continue;
                String path = k.substring(2);
                File f = new File(path);
                if (!f.isFile()) continue;
                String key = key(p, path);
                if (key == null) continue;
                JSONObject o = new JSONObject();
                o.put("key", key);
                o.put("name", f.getName());
                o.put("path", path);
                o.put("size", f.length());
                String name = f.getName();
                int dot = name.lastIndexOf('.');
                o.put("title", p.getString("ti:" + path, dot > 0 ? name.substring(0, dot) : name));
                int pg = p.getInt("p:" + path, -1), tot = p.getInt("t:" + path, 0);
                if (pg >= 0 && tot > 0) o.put("percent", Math.round(10000.0 * Math.min(1.0, (pg + 1.0) / tot)) / 10000.0);
                if (p.contains("c:" + path)) { o.put("chapter", p.getInt("c:" + path, 0)); o.put("offset", p.getInt("o:" + path, 0)); }
                String ch = p.getString("ch:" + path, null);
                if (ch != null) o.put("chapterTitle", ch);
                String sn = p.getString("sn:" + path, null);
                if (sn != null) o.put("snippet", sn);
                o.put("ts", (Long) e.getValue());
                books.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("v", 1);
            root.put("device", device);
            root.put("updated", System.currentTimeMillis());
            root.put("books", books);
            if (!DIR.isDirectory() && !DIR.mkdirs()) return;
            File tmp = new File(DIR, "progress.json.tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try { out.write(root.toString(1).getBytes("UTF-8")); } finally { out.close(); }
            tmp.renameTo(new File(DIR, "progress.json"));
        } catch (Throwable ignored) { }
    }

    /** 外部工具给这本书的进度（比本机上次阅读新的才算），没有返回 null。 */
    static JSONObject pending(SharedPreferences p, String path, long last) {
        try {
            File in = new File(DIR, "inbox");
            File[] fs = in.listFiles();
            if (fs == null || fs.length == 0) return null;
            String key = key(p, path);
            if (key == null) return null;
            JSONObject best = null;
            for (File f : fs) {
                if (!f.isFile() || !f.getName().endsWith(".json") || f.length() > MAX_BYTES) continue;
                JSONArray a = readOrNull(f);   // 经 MTP 写的文件不能先写临时名再改名：可能正写到一半，读不懂就先跳过
                if (a == null) continue;
                // 手机 / 电脑的钟和 Kindle 的钟常常差几分钟甚至几小时：除了条目自己的 ts，也看这个文件是什么时候写进来的
                // （经 Wi-Fi 接口和 MTP 写的文件用的是 Kindle 自己的钟），再留 10 分钟余量。用掉的条目会被 consume 删掉，
                // 所以留在 inbox 里的都是还没用过的新进度
                long when = Math.max(f.lastModified(), 0);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null || !key.equals(o.optString("key"))) continue;
                    if (Math.max(o.optLong("ts"), when) <= last - SKEW_MS) continue;
                    if (!o.has("percent") && !o.has("snippet")) continue;
                    if (best == null || o.optLong("ts") > best.optLong("ts")) best = o;
                }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 用掉这本书在 inbox 里的所有条目；文件空了就删。 */
    static void consume(String key) {
        try {
            File[] fs = new File(DIR, "inbox").listFiles();
            if (fs == null || key == null) return;
            for (File f : fs) {
                if (!f.isFile() || !f.getName().endsWith(".json") || f.length() > MAX_BYTES) continue;
                JSONObject root;
                try { root = read(f); } catch (Exception e) {
                    if (System.currentTimeMillis() - f.lastModified() > 86400000L) f.delete();   // 坏了一天以上的才清掉
                    continue;
                }
                JSONArray a = root.optJSONArray("books");
                if (a == null) { f.delete(); continue; }
                JSONArray keep = new JSONArray();
                boolean hit = false;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null && key.equals(o.optString("key"))) hit = true; else if (o != null) keep.put(o);
                }
                if (!hit) continue;
                if (keep.length() == 0) { f.delete(); continue; }
                root.put("books", keep);
                FileOutputStream out = new FileOutputStream(f);
                try { out.write(root.toString().getBytes("UTF-8")); } finally { out.close(); }
            }
        } catch (Throwable ignored) { }
    }

    private static JSONArray readOrNull(File f) {
        try { return read(f).optJSONArray("books"); } catch (Exception e) { return null; }
    }

    /** 管理网页 / 手机 / 电脑工具经 Wi-Fi 送来的进度：校验后原子写进 inbox，返回写入的条数。 */
    static int putInbox(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        JSONArray a = o.optJSONArray("books");
        if (a == null || a.length() == 0 || a.length() > 2000) throw new IllegalArgumentException("books");
        String src = o.optString("source", "phone").replaceAll("[^a-z0-9]", "");
        if (src.length() == 0 || src.length() > 16 || "veradroid".equals(src)) src = "phone";
        o.put("source", src);
        File in = new File(DIR, "inbox");
        in.mkdirs();
        long ts = System.currentTimeMillis();
        File tmp = new File(in, src + "-" + ts + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try { out.write(o.toString().getBytes("UTF-8")); } finally { out.close(); }
        if (!tmp.renameTo(new File(in, src + "-" + ts + ".json"))) { tmp.delete(); throw new java.io.IOException("rename"); }
        return a.length();
    }

    /** progress.json 原文（没有就是空清单）。 */
    static byte[] progressBytes() {
        File f = new File(DIR, "progress.json");
        try {
            if (f.isFile() && f.length() <= MAX_BYTES) return read(f).toString().getBytes("UTF-8");
        } catch (Exception ignored) { }
        try { return "{\"v\":1,\"books\":[]}".getBytes("UTF-8"); } catch (Exception e) { return new byte[0]; }
    }

    private static JSONObject read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) Math.min(f.length(), MAX_BYTES)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new JSONObject(new String(b, 0, n, "UTF-8"));
        } finally {
            in.close();
        }
    }

    /** 在 chapters 文本里找 snippet：先在 percent 估计的那章前后找，再全书；找到返回 {章, 位置}，否则 null。 */
    static int[] locate(java.util.List<String> texts, String snippet, double percent) {
        if (snippet == null) return null;
        String s = snippet.replace("\n", "").replace("\r", "").trim();
        if (s.length() > 24) s = s.substring(0, 24);
        if (s.length() < 6) return null;
        int n = texts.size();
        if (n == 0) return null;
        long total = 0;
        for (String t : texts) total += t.length();
        int guess = 0;
        if (percent > 0 && total > 0) {
            long want = (long) (percent * total), acc = 0;
            for (int i = 0; i < n; i++) { acc += texts.get(i).length(); if (acc >= want) { guess = i; break; } }
        }
        for (int d = 0; d < n; d++) {
            for (int sgn = 0; sgn < 2; sgn++) {
                int i = sgn == 0 ? guess + d : guess - d;
                if (i < 0 || i >= n || (d == 0 && sgn == 1)) continue;
                int at = squash(texts.get(i)).indexOf(s);
                if (at >= 0) return new int[] { i, unsquash(texts.get(i), at) };
            }
        }
        return null;
    }

    private static String squash(String t) { return t.replace("\n", "").replace("\r", ""); }
    /** 去掉换行后的位置换回原文位置。 */
    private static int unsquash(String t, int at) {
        int k = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\n' || c == '\r') continue;
            if (k == at) return i;
            k++;
        }
        return t.length();
    }
}
