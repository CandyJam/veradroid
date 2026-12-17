package com.veradroid.manager.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;

/**
 * VeraHome 内置管理服务（Transfer.java + WebAdmin.java，端口 8080，备用 8081 / 8090）的客户端。纯 Java，能在电脑上跑测试。
 * <ul>
 * <li>登录：POST /login，正文 "pin=1234"，成功后服务器发 Cookie vdt=&lt;会话&gt;（HttpOnly）。会话在服务开着期间不变。</li>
 * <li>所有 POST 要带 X-VD-Token（CSRF 令牌），令牌在 GET /api/state 的 "token" 字段里；403 + csrf:true 时重新取令牌再试一次。</li>
 * <li>Kindle 上 VeraDroid 锁屏时除了 /api/state 都回 423。</li>
 * <li>Host 头必须是 IP（防 DNS 重绑定），HttpURLConnection 用 IP 访问时正好是。</li>
 * </ul>
 */
public final class KindleApi {
    public static final int[] PORTS = { 8080, 8081, 8090 };

    public static class ApiException extends IOException {
        public final int code;
        public ApiException(int code, String msg) { super(msg); this.code = code; }
    }

    public interface Progress { void update(long done, long total); }

    public final String host;
    public final int port;
    private volatile String session = "", token = "";
    public int connectTimeout = 5000, readTimeout = 30000;

    public KindleApi(String host, int port) { this.host = host; this.port = port; }

    public String base() { return "http://" + (host.indexOf(':') >= 0 ? "[" + host + "]" : host) + ":" + port; }
    public String session() { return session; }
    public void setSession(String s) { session = s == null ? "" : s; }
    public boolean loggedIn() { return session.length() > 0; }

    private HttpURLConnection open(String path, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base() + path).openConnection();
        c.setConnectTimeout(connectTimeout);
        c.setReadTimeout(readTimeout);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        if (session.length() > 0) c.setRequestProperty("Cookie", "vdt=" + session);
        return c;
    }

    static byte[] readAll(InputStream in, int max) throws IOException {
        if (in == null) return new byte[0];
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int k;
            while ((k = in.read(b)) > 0) {
                bo.write(b, 0, k);
                if (bo.size() > max) throw new IOException("回复太大");
            }
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    private static InputStream body(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        return code >= 400 ? c.getErrorStream() : c.getInputStream();
    }

    private static Map<String, Object> parseObj(byte[] b) {
        try { return Json.obj(Json.parse(new String(b, "UTF-8"))); } catch (Exception e) { return null; }
    }

    private Map<String, Object> finish(HttpURLConnection c) throws IOException {
        try {
            int code = c.getResponseCode();
            Map<String, Object> m = parseObj(readAll(body(c), 8 * 1024 * 1024));
            check(code, m);
            return m;
        } finally {
            c.disconnect();
        }
    }

    private void check(int code, Map<String, Object> m) throws ApiException {
        String msg = m == null ? null : Json.str(m, "msg", null);
        if (code == 401) { session = ""; throw new ApiException(401, "登录已失效，请重新输入 Kindle 屏幕上的 PIN"); }
        if (code == 423) throw new ApiException(423, msg != null ? msg : "Kindle 上的 VeraDroid 锁屏了，请先在 Kindle 上解锁");
        if (code == 404) throw new ApiException(404, "Kindle 上的 VeraDroid 版本太旧，不支持这个功能（请先更新）");
        if (code >= 400) throw new ApiException(code, msg != null ? msg : "Kindle 回复出错（" + code + "）");
        if (m == null) throw new ApiException(code, "Kindle 回复的内容看不懂");
    }

    // ------------------------------------------------------------------ 发现 / 登录

    /** 这个地址上是不是 VeraDroid 的管理服务（没登录时 /api/state 回 401 {"login":true}）。 */
    public static boolean probe(String host, int port, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            KindleApi a = new KindleApi(host, port);
            c = (HttpURLConnection) new URL(a.base() + "/api/state").openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs * 3);
            int code = c.getResponseCode();
            String s = new String(readAll(body(c), 65536), "UTF-8");
            return (code == 401 && s.contains("\"login\"")) || (code == 200 && s.contains("\"token\""));
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 用 PIN 登录；成功后自动取一次令牌。PIN 不对 / 输错太多次抛 ApiException（中文原因）。 */
    public void login(String pin) throws IOException {
        HttpURLConnection c = open("/login", "POST");
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] b = ("pin=" + URLEncoder.encode(pin.trim(), "UTF-8")).getBytes("UTF-8");
            c.setFixedLengthStreamingMode(b.length);
            OutputStream o = c.getOutputStream();
            o.write(b);
            o.close();
            int code = c.getResponseCode();
            Map<String, Object> m = parseObj(readAll(body(c), 65536));
            if (code == 200) {
                String sid = null;
                Map<String, List<String>> hs = c.getHeaderFields();
                for (Map.Entry<String, List<String>> e : hs.entrySet()) {
                    if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie")) continue;
                    for (String v : e.getValue()) {
                        String t = v.trim();
                        if (t.startsWith("vdt=")) { int semi = t.indexOf(';'); sid = semi > 0 ? t.substring(4, semi) : t.substring(4); }
                    }
                }
                if (sid == null || sid.isEmpty()) throw new ApiException(500, "登录成功但没拿到会话，请重试");
                session = sid;
                state();
                return;
            }
            String msg = m == null ? null : Json.str(m, "msg", null);
            if (code == 429) throw new ApiException(429, msg != null ? msg : "输错次数太多，请稍后再试");
            if (code == 401) throw new ApiException(401, "PIN 不对，请看 Kindle 屏幕上显示的 4 位数字");
            throw new ApiException(code, msg != null ? msg : "登录失败（" + code + "）");
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ 通用

    public Map<String, Object> get(String path) throws IOException { return finish(open(path, "GET")); }

    public Map<String, Object> post(String path, Map<String, Object> body) throws IOException {
        for (int attempt = 0; ; attempt++) {
            if (token.isEmpty()) state();
            HttpURLConnection c = open(path, "POST");
            try {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("X-VD-Token", token);
                byte[] b = Json.write(body == null ? Json.map() : body).getBytes("UTF-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream o = c.getOutputStream();
                o.write(b);
                o.close();
                int code = c.getResponseCode();
                Map<String, Object> m = parseObj(readAll(body(c), 8 * 1024 * 1024));
                if (code == 403 && m != null && Json.bool(m, "csrf", false) && attempt == 0) { token = ""; continue; }
                check(code, m);
                return m;
            } finally {
                c.disconnect();
            }
        }
    }

    /** GET 二进制（截屏 PNG、下载文件）写到 out。 */
    public long download(String path, OutputStream out, Progress p) throws IOException {
        HttpURLConnection c = open(path, "GET");
        c.setReadTimeout(Math.max(readTimeout, 60000));
        try {
            int code = c.getResponseCode();
            if (code != 200) {
                Map<String, Object> m = parseObj(readAll(body(c), 65536));
                if (code == 404 && m == null) throw new ApiException(404, "Kindle 上没有这个文件");
                check(code, m);
                throw new ApiException(code, "下载失败（" + code + "）");
            }
            long total = c.getContentLength();
            InputStream in = c.getInputStream();
            try {
                byte[] b = new byte[65536];
                long done = 0;
                int k;
                while ((k = in.read(b)) > 0) {
                    out.write(b, 0, k);
                    done += k;
                    if (p != null) p.update(done, total);
                }
                if (total >= 0 && done != total) throw new IOException("下载不完整");
                return done;
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    public byte[] getBytes(String path, int max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        download(path, bo, null);
        if (bo.size() > max) throw new IOException("太大");
        return bo.toByteArray();
    }

    // ------------------------------------------------------------------ 具体接口

    public Map<String, Object> state() throws IOException {
        Map<String, Object> m = get("/api/state");
        String t = Json.str(m, "token", "");
        if (t.length() > 0) token = t;
        return m;
    }

    /** /api/files：Books（安卓）和 kindle（Kindle 书库 = documents）两个目录的文件。 */
    public List<Object> files() throws IOException { return Json.arr(get("/api/files").get("files")); }

    public Map<String, Object> delete(String dir, String name) throws IOException {
        return post("/api/delete", Json.map("dir", dir, "name", name));
    }

    public static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    /** root = "kindle"（documents）或 "sdcard"（/data/media/0），path 相对它。 */
    public long fetch(String root, String path, OutputStream out, Progress p) throws IOException {
        return download("/api/fs/get?root=" + enc(root) + "&path=" + enc(path), out, p);
    }

    /**
     * 上传一个文件（multipart，字段名 file）。to = "kindle"（Kindle 书库 / documents）或 "books"（安卓 Books）。
     * 服务器要求 Content-Length，这里用定长流式上传，不把整本书读进内存。
     */
    public Map<String, Object> upload(String to, String fileName, InputStream data, long length, Progress p) throws IOException {
        if (token.isEmpty()) state();
        String boundary = "----vdphone" + Long.toHexString(System.nanoTime());
        String safe = fileName.replace("\"", "_").replace("\r", "_").replace("\n", "_");
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + safe
            + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8");
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes("UTF-8");
        HttpURLConnection c = open("/api/upload?to=" + enc(to), "POST");
        c.setReadTimeout(Math.max(readTimeout, 120000));
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            c.setRequestProperty("X-VD-Token", token);
            c.setFixedLengthStreamingMode(head.length + length + tail.length);
            OutputStream o = c.getOutputStream();
            o.write(head);
            byte[] b = new byte[65536];
            long done = 0;
            int k;
            while (done < length && (k = data.read(b, 0, (int) Math.min(b.length, length - done))) > 0) {
                o.write(b, 0, k);
                done += k;
                if (p != null) p.update(done, length);
            }
            if (done != length) throw new IOException("文件读取不完整");
            o.write(tail);
            o.close();
            int code = c.getResponseCode();
            Map<String, Object> m = parseObj(readAll(body(c), 1024 * 1024));
            if (code == 403 && m != null && Json.bool(m, "csrf", false)) { token = ""; throw new ApiException(403, "令牌过期了，请再试一次"); }
            check(code, m);
            // 回复里 results 数组的第一项是这个文件的结果
            List<Object> rs = Json.arr(m.get("results"));
            if (rs != null && !rs.isEmpty()) {
                Map<String, Object> r = Json.obj(rs.get(0));
                if (r != null && !Json.bool(r, "ok", true)) throw new ApiException(200, Json.str(r, "msg", "上传失败"));
            } else if (!Json.bool(m, "ok", true)) {
                throw new ApiException(200, Json.str(m, "msg", "上传失败"));
            }
            return m;
        } finally {
            c.disconnect();
        }
    }

    // ---- 进度同步（Wi-Fi）：Kindle 端需要提供这两个接口（见 README “Wi-Fi 进度同步接口”）

    /** GET /api/sync/progress：原样返回 documents/.vdsync/progress.json 的内容。 */
    public String syncProgress() throws IOException {
        HttpURLConnection c = open("/api/sync/progress", "GET");
        try {
            int code = c.getResponseCode();
            byte[] b = readAll(body(c), com.veradroid.manager.core.Progress.MAX_BYTES + 1);
            if (code == 200) return new String(b, "UTF-8");
            if (code == 404) throw new ApiException(404, "Kindle 上的 VeraDroid 还不支持 Wi-Fi 同步进度，请用数据线连接（或先更新 VeraDroid）");
            check(code, parseObj(b));
            throw new ApiException(code, "读取进度失败");
        } finally {
            c.disconnect();
        }
    }

    /** POST /api/sync/inbox：正文就是一个 inbox 文件的内容，Kindle 写进 documents/.vdsync/inbox/。 */
    public void syncInbox(String inboxJson) throws IOException {
        try {
            Map<String, Object> m = post("/api/sync/inbox", Json.obj(Json.parse(inboxJson)));
            if (!Json.bool(m, "ok", true)) throw new ApiException(200, Json.str(m, "msg", "写入失败"));
        } catch (ApiException e) {
            if (e.code == 404) throw new ApiException(404, "Kindle 上的 VeraDroid 还不支持 Wi-Fi 同步进度，请用数据线连接（或先更新 VeraDroid）");
            throw e;
        }
    }
}
