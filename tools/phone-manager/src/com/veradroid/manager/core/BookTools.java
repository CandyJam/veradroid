package com.veradroid.manager.core;

import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 书籍工具的纯逻辑：重复书查找、书库排序。 */
public final class BookTools {
    private BookTools() { }

    /** 比较书名用：去扩展名、去“ (1)”这类副本后缀、去括号里的来源标注和标点空格、全角转半角、小写 */
    public static String normTitle(String name) {
        String b = KPaths.base(name == null ? "" : name);
        b = Normalizer.normalize(b, Normalizer.Form.NFKC).toLowerCase(Locale.US);
        b = b.replaceAll("\\s*[\\(（\\[【]\\s*\\d+\\s*[\\)）\\]】]\\s*$", "");     // 书名 (1)
        b = b.replaceAll("[-_ ]+(copy|副本)$", "");
        b = b.replaceAll("[\\s\\p{Punct}·•　，。！？、；：“”‘’《》〈〉「」『』（）【】]+", "");
        return b;
    }

    /** 同名不同格式（或同名副本）：normTitle 一样的两本以上 */
    public static List<List<KFile>> sameName(List<KFile> books) {
        Map<String, List<KFile>> m = new LinkedHashMap<String, List<KFile>>();
        for (KFile f : books) {
            if (f.folder) continue;
            String k = normTitle(f.name);
            if (k.isEmpty()) continue;
            List<KFile> g = m.get(k);
            if (g == null) { g = new ArrayList<KFile>(); m.put(k, g); }
            g.add(f);
        }
        List<List<KFile>> r = new ArrayList<List<KFile>>();
        for (List<KFile> g : m.values()) if (g.size() > 1) r.add(g);
        return r;
    }

    /** 同样大小的（还要再比哈希才算重复） */
    public static List<List<KFile>> sameSize(List<KFile> books) {
        Map<Long, List<KFile>> m = new LinkedHashMap<Long, List<KFile>>();
        for (KFile f : books) {
            if (f.folder || f.size <= 0) continue;
            List<KFile> g = m.get(f.size);
            if (g == null) { g = new ArrayList<KFile>(); m.put(f.size, g); }
            g.add(f);
        }
        List<List<KFile>> r = new ArrayList<List<KFile>>();
        for (List<KFile> g : m.values()) if (g.size() > 1) r.add(g);
        return r;
    }

    /** 同大小的一组里按哈希再分：hash.get(path) 一样的两本以上才算内容完全相同 */
    public static List<List<KFile>> sameHash(List<KFile> group, Map<String, String> hash) {
        Map<String, List<KFile>> m = new LinkedHashMap<String, List<KFile>>();
        for (KFile f : group) {
            String h = hash.get(f.path);
            if (h == null) continue;
            List<KFile> g = m.get(f.size + ":" + h);
            if (g == null) { g = new ArrayList<KFile>(); m.put(f.size + ":" + h, g); }
            g.add(f);
        }
        List<List<KFile>> r = new ArrayList<List<KFile>>();
        for (List<KFile> g : m.values()) if (g.size() > 1) r.add(g);
        return r;
    }

    /** 一组完全相同的书里建议删哪些：留最早的那本（时间一样留名字最短的），其余建议删 */
    public static List<KFile> suggestDelete(List<KFile> same) {
        List<KFile> s = new ArrayList<KFile>(same);
        Collections.sort(s, new Comparator<KFile>() {
            @Override public int compare(KFile a, KFile b) {
                if (a.time != b.time && a.time > 0 && b.time > 0) return a.time < b.time ? -1 : 1;
                if (a.name.length() != b.name.length()) return a.name.length() - b.name.length();
                return a.name.compareTo(b.name);
            }
        });
        return s.subList(1, s.size());
    }

    public static final String BY_TIME = "time", BY_SIZE = "size", BY_EXT = "ext", BY_NAME = "name";

    /** 书库排序：时间 / 大小从大到小；格式、名字按字母，格式相同再按名字 */
    public static void sort(List<KFile> list, final String by) {
        Collections.sort(list, new Comparator<KFile>() {
            @Override public int compare(KFile a, KFile b) {
                int c;
                if (BY_SIZE.equals(by)) c = Long.compare(b.size, a.size);
                else if (BY_EXT.equals(by)) c = KPaths.ext(a.name).compareTo(KPaths.ext(b.name));
                else if (BY_NAME.equals(by)) c = 0;
                else c = Long.compare(b.time, a.time);
                if (c == 0) c = a.name.compareToIgnoreCase(b.name);
                return c;
            }
        });
    }

    /** 一边写一边算 SHA-1 的输出流（拉书时用，不占内存） */
    public static final class Sha1Out extends OutputStream {
        private final MessageDigest md;
        public long count;
        public Sha1Out() {
            try { md = MessageDigest.getInstance("SHA-1"); } catch (Exception e) { throw new IllegalStateException(e); }
        }
        @Override public void write(int b) { md.update((byte) b); count++; }
        @Override public void write(byte[] b, int o, int n) { md.update(b, o, n); count += n; }
        public String hex() {
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) s.append(String.format(Locale.US, "%02x", x & 0xff));
            return s.toString();
        }
    }
}
