package com.veradroid.manager.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * StarDict 词典校验：每本词典 = 同名的 .ifo + .idx（或 .idx.gz）+ .dict（或 .dict.dz），.syn 可选。
 * 放到 Kindle 的 documents/dict/&lt;书名&gt;/ 给 VeraDroid 自带阅读器用。
 */
public final class StarDict {
    public static final String MAGIC = "StarDict's dict ifo file";

    private StarDict() { }

    public static final class Ifo {
        public String version = "", bookname = "", sametypesequence = "";
        public long wordcount = -1, idxfilesize = -1, synwordcount = -1;
        public boolean valid;
    }

    public static Ifo parseIfo(String text) {
        Ifo r = new Ifo();
        if (text == null) return r;
        String s = text.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = s.split("\n");
        if (lines.length == 0 || !lines[0].trim().equals(MAGIC)) return r;
        for (int i = 1; i < lines.length; i++) {
            int eq = lines[i].indexOf('=');
            if (eq <= 0) continue;
            String k = lines[i].substring(0, eq).trim().toLowerCase(Locale.US), v = lines[i].substring(eq + 1).trim();
            if (k.equals("version")) r.version = v;
            else if (k.equals("bookname")) r.bookname = v;
            else if (k.equals("wordcount")) r.wordcount = num(v);
            else if (k.equals("idxfilesize")) r.idxfilesize = num(v);
            else if (k.equals("synwordcount")) r.synwordcount = num(v);
            else if (k.equals("sametypesequence")) r.sametypesequence = v;
        }
        r.valid = !r.bookname.isEmpty() && r.wordcount >= 0;
        return r;
    }

    private static long num(String v) { try { return Long.parseLong(v.trim()); } catch (NumberFormatException e) { return -1; } }

    /** 一本词典的文件（都是传进来的原路径） */
    public static final class Dict {
        public final String dir, base;
        public String ifo, idx, dict, syn;
        public final List<String> files = new ArrayList<String>();
        Dict(String dir, String base) { this.dir = dir; this.base = base; }
        public boolean complete() { return ifo != null && idx != null && dict != null; }
        /** 缺什么（给用户看） */
        public String missing() {
            List<String> m = new ArrayList<String>();
            if (ifo == null) m.add(".ifo");
            if (idx == null) m.add(".idx");
            if (dict == null) m.add(".dict 或 .dict.dz");
            StringBuilder b = new StringBuilder();
            for (String x : m) { if (b.length() > 0) b.append("、"); b.append(x); }
            return b.toString();
        }
    }

    /** 文件名 → {主名, 类型}；不是词典文件返回 null */
    public static String[] split(String name) {
        String n = name.toLowerCase(Locale.US);
        String[][] kinds = { { ".idx.gz", "idx" }, { ".dict.dz", "dict" }, { ".syn.dz", "syn" }, { ".ifo", "ifo" }, { ".idx", "idx" }, { ".dict", "dict" }, { ".syn", "syn" } };
        for (String[] k : kinds) if (n.endsWith(k[0]) && n.length() > k[0].length()) return new String[] { name.substring(0, name.length() - k[0].length()), k[1] };
        return null;
    }

    /** 按“所在文件夹 + 主名”分组（路径用 / 分隔；隐藏文件和 __MACOSX 不算） */
    public static List<Dict> group(List<String> paths) {
        Map<String, Dict> m = new LinkedHashMap<String, Dict>();
        for (String p : paths) {
            if (p == null || p.contains("__MACOSX")) continue;
            String name = p.substring(p.lastIndexOf('/') + 1);
            if (name.startsWith(".")) continue;
            String[] sk = split(name);
            if (sk == null) continue;
            String dir = KPaths.parent(p);
            String key = dir + "/" + sk[0].toLowerCase(Locale.US);
            Dict d = m.get(key);
            if (d == null) { d = new Dict(dir, sk[0]); m.put(key, d); }
            d.files.add(p);
            if (sk[1].equals("ifo")) d.ifo = p;
            else if (sk[1].equals("idx")) { if (d.idx == null || !p.toLowerCase(Locale.US).endsWith(".gz")) d.idx = p; }
            else if (sk[1].equals("dict")) { if (d.dict == null || p.toLowerCase(Locale.US).endsWith(".dz")) d.dict = p; }
            else d.syn = p;
        }
        return new ArrayList<Dict>(m.values());
    }

    /** 校验 .ifo 和实际 .idx 大小（idx 没压缩时）；没问题返回 null */
    public static String problem(Dict d, Ifo ifo, long idxSize) {
        if (!d.complete()) return "缺少 " + d.missing();
        if (ifo == null || !ifo.valid) return ".ifo 文件格式不对（第一行应是 " + MAGIC + "）";
        if (idxSize >= 0 && ifo.idxfilesize >= 0 && !d.idx.toLowerCase(Locale.US).endsWith(".gz") && idxSize != ifo.idxfilesize)
            return ".idx 大小和 .ifo 里写的不一样（文件可能不完整）";
        return null;
    }

    /** documents/dict 下的文件夹名 */
    public static String folderName(Ifo ifo, String fallback) {
        return KPaths.safeName(ifo != null && !ifo.bookname.isEmpty() ? ifo.bookname : fallback, "词典");
    }
}
