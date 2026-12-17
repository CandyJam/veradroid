package com.veradroid.manager.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * documents/.vdsync/progress.json（只读）和 inbox/*.json（手机写）的格式，见 docs/progress-sync.md。
 */
public final class Progress {
    public static final String DIR = ".vdsync";
    public static final String FILE = "progress.json";
    public static final String INBOX = "inbox";
    public static final int MAX_BYTES = 1024 * 1024;

    /** Kindle 书库在 Android 里的位置（三个机型家族都一样）。 */
    public static final String KINDLE_LIB = "/data/media/0/KindleLibrary/";
    static final String[] ANDROID_ROOTS = { "/data/media/0/", "/sdcard/", "/storage/emulated/0/", "/storage/self/primary/" };

    public static final class Entry {
        public String key = "", name = "", path = "", title = "", chapterTitle = "", snippet = "";
        public long size, ts;
        public double percent = -1;
        public int chapter = -1, offset = -1;

        public String displayTitle() {
            if (title != null && title.length() > 0) return title;
            String n = name;
            if ((n == null || n.isEmpty()) && path != null) { int s = path.lastIndexOf('/'); n = s >= 0 ? path.substring(s + 1) : path; }
            if (n == null) n = "";
            int dot = n.lastIndexOf('.');
            return dot > 0 ? n.substring(0, dot) : n;
        }

        /** 0–100 的整数百分比；没有 percent 时 -1。 */
        public int percentInt() { return percent < 0 ? -1 : (int) Math.round(Math.min(1, percent) * 100); }
    }

    public static final class Doc {
        public String device = "";
        public long updated;
        public final List<Entry> books = new ArrayList<Entry>();
    }

    private Progress() { }

    public static Doc parse(String json) {
        if (json != null && json.length() > MAX_BYTES) throw new IllegalArgumentException("文件太大");
        Map<String, Object> root = Json.obj(Json.parse(json));
        if (root == null) throw new IllegalArgumentException("不是对象");
        Doc d = new Doc();
        d.device = Json.str(root, "device", "");
        d.updated = Json.num(root, "updated", 0);
        List<Object> arr = Json.arr(root.get("books"));
        Map<String, Entry> byKey = new LinkedHashMap<String, Entry>();
        if (arr != null) for (Object o : arr) {
            Map<String, Object> m = Json.obj(o);
            if (m == null) continue;
            Entry e = new Entry();
            e.key = Json.str(m, "key", "");
            if (e.key.isEmpty()) continue;
            e.name = Json.str(m, "name", "");
            e.path = Json.str(m, "path", "");
            e.size = Json.num(m, "size", 0);
            e.title = Json.str(m, "title", "");
            e.percent = Json.dbl(m, "percent", -1);
            e.chapter = (int) Json.num(m, "chapter", -1);
            e.offset = (int) Json.num(m, "offset", -1);
            e.chapterTitle = Json.str(m, "chapterTitle", "");
            e.snippet = Json.str(m, "snippet", "");
            e.ts = Json.num(m, "ts", 0);
            Entry old = byKey.get(e.key);
            if (old == null || e.ts > old.ts) byKey.put(e.key, e);   // 同一本书以 ts 新的为准
        }
        d.books.addAll(byKey.values());
        Collections.sort(d.books, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) { return Long.compare(b.ts, a.ts); }
        });
        return d;
    }

    /** 手机 → Kindle 的一条进度。 */
    public static Map<String, Object> inboxEntry(String key, String name, String title, double percent, String snippet, long ts) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("key", key);
        if (name != null && name.length() > 0) m.put("name", name);
        if (title != null && title.length() > 0) m.put("title", title);
        m.put("percent", Math.round(Math.max(0, Math.min(1, percent)) * 10000) / 10000.0);
        if (snippet != null && snippet.length() > 0) m.put("snippet", snippet);
        m.put("ts", ts);
        return m;
    }

    public static String inboxJson(List<Map<String, Object>> entries, String device, long now) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("v", 1L);
        m.put("source", "phone");
        m.put("device", device == null ? "phone" : device);
        m.put("updated", now);
        m.put("books", new ArrayList<Object>(entries));
        return Json.write(m);
    }

    public static String inboxName(long ts) { return "phone-" + ts + ".json"; }
    public static String inboxTmpName(long ts) { return "phone-" + ts + ".tmp"; }

    /**
     * 这本书在哪能拿到：{"kindle", 相对 documents 的路径} 或 {"sdcard", 相对 /data/media/0 的路径}；认不出返回 null。
     * 数据线只能看到 kindle；Wi-Fi 两个都行（/api/fs/get?root=kindle|sdcard&path=…）。
     */
    public static String[] locateFile(String path) {
        if (path == null || path.isEmpty()) return null;
        if (path.startsWith(KINDLE_LIB)) return new String[] { "kindle", path.substring(KINDLE_LIB.length()) };
        for (String r : new String[] { "/mnt/us/documents/", "/mnt/base-us/documents/", "/storage/emulated/0/KindleLibrary/", "/sdcard/KindleLibrary/" })
            if (path.startsWith(r)) return new String[] { "kindle", path.substring(r.length()) };
        for (String r : ANDROID_ROOTS) if (path.startsWith(r)) return new String[] { "sdcard", path.substring(r.length()) };
        return null;
    }

    public static String percentText(double p) {
        if (p < 0) return "—";
        return Math.round(Math.min(1, p) * 1000) / 10.0 + "%";
    }
}
