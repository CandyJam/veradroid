package com.veradroid.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.veradroid.manager.core.Progress;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 把手机上的阅读位置写进 Kindle 的 documents/.vdsync/inbox/（docs/progress-sync.md）。 */
final class Sync {
    private Sync() { }

    static void saveSnippet(Context c, String key, String snippet, String name, String title) {
        Lib.prefs(c).edit().putString("snip:" + key, snippet).putString("name:" + key, name).putString("title:" + key, title).apply();
    }

    /** 手机上读过、还没同步（或同步后又读了）的书的 key。 */
    static List<String> pending(Context c) {
        List<String> r = new ArrayList<String>();
        for (File f : Lib.books(c)) {
            try {
                String k = Lib.key(c, f);
                long ts = Lib.ts(c, k);
                if (ts > 0 && ts > Lib.synced(c, k) && !r.contains(k)) r.add(k);
            } catch (IOException ignored) { }
        }
        return r;
    }

    /** 写一个 inbox 文件，返回写了几本。 */
    static int push(Context c, Store s, List<String> keys) throws IOException {
        SharedPreferences p = Lib.prefs(c);
        List<Map<String, Object>> es = new ArrayList<Map<String, Object>>();
        List<Long> tss = new ArrayList<Long>();
        for (String k : keys) {
            long ts = Lib.ts(c, k);
            double pct = Lib.pct(c, k);
            if (ts <= 0 || pct < 0) continue;
            es.add(Progress.inboxEntry(k, p.getString("name:" + k, ""), p.getString("title:" + k, ""), pct, p.getString("snip:" + k, ""), ts));
            tss.add(ts);
        }
        if (es.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        String json = Progress.inboxJson(es, "VeraDroid 管家 · " + Build.MANUFACTURER + " " + Build.MODEL, now);
        s.writeInbox(Progress.inboxName(now), json);
        for (int i = 0; i < es.size(); i++) Lib.markSynced(c, (String) es.get(i).get("key"), tss.get(i));
        return es.size();
    }
}
