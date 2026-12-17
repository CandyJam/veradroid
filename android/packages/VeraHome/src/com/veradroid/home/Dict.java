package com.veradroid.home;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 自带阅读器的查字典（#293）：用用户自己放进来的 StarDict 词典（.ifo / .idx / .dict 或 .dict.dz），不自带有版权的词典。
 * 放在 Kindle 书库的 dict 文件夹（documents/dict，插线就能拷）或 /sdcard/VeraDroid/dict，可以再分一层子文件夹。
 *
 * 查法：从长按的那个字开始，取 1~8 个字的所有前缀，一次顺读 .idx 找出哪些是词条（不把整个索引读进内存，低内存机型也能用），
 * 最长的词条排前面。.dict.dz 第一次用时解压一份到同目录的 .cache 里，以后按偏移直接读。
 */
final class Dict {
    private Dict() { }

    static final String[] DIRS = { "/data/media/0/KindleLibrary/dict", "/data/media/0/VeraDroid/dict" };
    static final String WHERE = "把 StarDict 格式的词典（同名的 .ifo、.idx、.dict 或 .dict.dz 几个文件）放进 Kindle 书库的 dict 文件夹"
        + "（插数据线后在 documents 里新建 dict），或者 VeraDroid/dict，再回来长按查字。可以放好几本，每本一个子文件夹也行。";

    static final class Book {
        final String name, sts;
        final File idx, dict, dz;
        final boolean bits64;
        Book(String name, String sts, File idx, File dict, File dz, boolean bits64) {
            this.name = name; this.sts = sts; this.idx = idx; this.dict = dict; this.dz = dz; this.bits64 = bits64;
        }
    }

    static final class Hit {
        final String book, word, text;
        Hit(String book, String word, String text) { this.book = book; this.word = word; this.text = text; }
    }

    /** 没找到能用的词典时，看看文件夹里放了些什么，说清楚差在哪（群里：“放了 .dict 还说没词典”——只放了三个文件里的一个） */
    static String why() {
        List<String> lone = new ArrayList<String>(), other = new ArrayList<String>();
        for (String d : DIRS) whyScan(new File(d), lone, other, 0);
        StringBuilder m = new StringBuilder();
        if (!lone.isEmpty()) m.append("找到了 ").append(join(lone)).append("，但缺少同名的 .ifo 和 .idx：StarDict 词典是 .ifo、.idx、.dict（或 .dict.dz）几个文件一套，要放在一起。\n\n");
        if (!other.isEmpty()) m.append(join(other)).append(" 不是 StarDict 格式（MDict 的 .mdx、Kindle 自带的词典都还不支持），请换 StarDict 版本的词典。\n\n");
        return m.append(WHERE).toString();
    }
    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size() && i < 3; i++) { if (i > 0) b.append("、"); b.append(l.get(i)); }
        if (l.size() > 3) b.append(" 等 ").append(l.size()).append(" 个");
        return b.toString();
    }
    private static void whyScan(File dir, List<String> lone, List<String> other, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName(), ln = n.toLowerCase(java.util.Locale.US);
            if (f.isDirectory() && depth < 1 && !n.startsWith(".")) { whyScan(f, lone, other, depth + 1); continue; }
            if (!f.isFile()) continue;
            if (ln.endsWith(".dict") || ln.endsWith(".dict.dz") || ln.endsWith(".idx")) {
                String base = n.substring(0, n.length() - (ln.endsWith(".dict.dz") ? 8 : ln.endsWith(".dict") ? 5 : 4));
                if (!new File(dir, base + ".ifo").isFile() && !new File(dir, base + ".IFO").isFile()) lone.add(n);
            } else if (ln.endsWith(".mdx") || ln.endsWith(".mdd") || ln.endsWith(".azw") || ln.endsWith(".mobi") || ln.endsWith(".prc")) other.add(n);
        }
    }

    /** 找到的词典（每次查都重新看一眼文件夹：用户随时可能拷进来新的）。 */
    static List<Book> books() {
        List<Book> out = new ArrayList<Book>();
        for (String d : DIRS) scan(new File(d), out, 0);
        return out;
    }

    private static void scan(File dir, List<Book> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory() && depth < 1 && !f.getName().startsWith(".")) scan(f, out, depth + 1);
            else if (f.isFile() && f.getName().toLowerCase(java.util.Locale.US).endsWith(".ifo")) {
                Book b = open(f);
                if (b != null) out.add(b);
            }
        }
    }

    private static Book open(File ifo) {
        try {
            Map<String, String> kv = new HashMap<String, String>();
            byte[] raw = readSome(ifo, 65536);
            for (String line : new String(raw, "UTF-8").split("\n")) {
                int k = line.indexOf('=');
                if (k > 0) kv.put(line.substring(0, k).trim(), line.substring(k + 1).trim());
            }
            String base = ifo.getPath().substring(0, ifo.getPath().length() - 4);
            File idx = new File(base + ".idx");
            if (!idx.isFile()) return null;   // .idx.gz 少见，不支持
            File dict = new File(base + ".dict"), dz = new File(base + ".dict.dz");
            if (!dict.isFile() && !dz.isFile()) return null;
            String name = kv.containsKey("bookname") ? kv.get("bookname") : ifo.getName();
            return new Book(name, kv.get("sametypesequence"), idx, dict.isFile() ? dict : null, dz.isFile() ? dz : null,
                "64".equals(kv.get("idxoffsetbits")));
        } catch (Throwable t) {
            return null;
        }
    }

    /** text 里从 at 开始的那个词：每本词典给出命中的词条（最长的在前），最多 6 条。 */
    static List<Hit> lookup(List<Book> books, String text, int at) {
        List<Hit> hits = new ArrayList<Hit>();
        if (text == null || at < 0 || at >= text.length()) return hits;
        // 候选：从 at 起 1~8 个字（跳过前面的空白和标点）；英文按整个单词
        while (at < text.length() && !Character.isLetterOrDigit(text.charAt(at))) at++;
        if (at >= text.length()) return hits;
        List<String> cands = new ArrayList<String>();
        char c0 = text.charAt(at);
        if (c0 < 0x2E80) {
            int s = at, e = at;
            while (s > 0 && Character.isLetter(text.charAt(s - 1)) && text.charAt(s - 1) < 0x2E80) s--;
            while (e < text.length() && Character.isLetter(text.charAt(e)) && text.charAt(e) < 0x2E80) e++;
            String w = text.substring(s, e);
            cands.add(w);
            String lw = w.toLowerCase(java.util.Locale.US);
            if (!lw.equals(w)) cands.add(lw);
        } else {
            for (int n = 1; n <= 8 && at + n <= text.length(); n++) {
                char ch = text.charAt(at + n - 1);
                if (Character.isWhitespace(ch) || !Character.isLetterOrDigit(ch)) break;
                cands.add(text.substring(at, at + n));
            }
        }
        for (Book b : books) {
            try {
                Map<String, long[]> found = scanIdx(b, cands);
                List<String> words = new ArrayList<String>(found.keySet());
                java.util.Collections.sort(words, new java.util.Comparator<String>() {
                    @Override public int compare(String x, String y) { return y.length() - x.length(); }
                });
                for (String w : words) {
                    long[] p = found.get(w);
                    String def = read(b, p[0], (int) p[1]);
                    if (def != null && def.length() > 0) hits.add(new Hit(b.name, w, def));
                    if (hits.size() >= 6) return hits;
                }
            } catch (Throwable ignored) { }
        }
        return hits;
    }

    /** 顺读一遍 .idx，记下候选里哪些是词条：词 → {偏移, 长度}。 */
    private static Map<String, long[]> scanIdx(Book b, List<String> cands) throws Exception {
        Map<String, long[]> out = new HashMap<String, long[]>();
        Map<String, String> want = new HashMap<String, String>();
        int maxLen = 0;
        for (String c : cands) { want.put(c, c); maxLen = Math.max(maxLen, c.getBytes("UTF-8").length); }
        InputStream in = new BufferedInputStream(new FileInputStream(b.idx), 65536);
        try {
            byte[] w = new byte[512];
            int ob = b.bits64 ? 8 : 4;
            while (true) {
                int n = 0, ch;
                while ((ch = in.read()) > 0) { if (n < w.length) w[n] = (byte) ch; n++; }
                if (ch < 0) break;
                long off = 0, size = 0;
                for (int i = 0; i < ob; i++) { int v = in.read(); if (v < 0) return out; off = (off << 8) | v; }
                for (int i = 0; i < 4; i++) { int v = in.read(); if (v < 0) return out; size = (size << 8) | v; }
                if (n > maxLen || n > w.length) continue;
                String word = new String(w, 0, n, "UTF-8");
                if (want.containsKey(word) && !out.containsKey(word)) {
                    out.put(word, new long[] { off, size });
                    if (out.size() == want.size()) break;
                }
            }
        } finally {
            in.close();
        }
        return out;
    }

    private static String read(Book b, long off, int size) throws Exception {
        if (size <= 0 || size > 1 << 20) return null;
        File f = b.dict != null ? b.dict : unpacked(b);
        if (f == null) return null;
        RandomAccessFile r = new RandomAccessFile(f, "r");
        byte[] buf = new byte[size];
        try { r.seek(off); r.readFully(buf); } finally { r.close(); }
        return render(b.sts, buf);
    }

    /** .dict.dz → .cache/xxx.dict（只做一次；dictzip 本身就是 gzip，整个解开即可）。 */
    private static synchronized File unpacked(Book b) {
        File dir = new File(b.dz.getParentFile(), ".cache");
        File out = new File(dir, b.dz.getName().replace(".dict.dz", "") + "-" + b.dz.length() + ".dict");
        if (out.isFile()) return out;
        dir.mkdirs();
        File tmp = new File(dir, out.getName() + ".tmp");
        try {
            InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(b.dz), 65536), 65536);
            FileOutputStream o = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            } finally { o.close(); in.close(); }
            return tmp.renameTo(out) ? out : null;
        } catch (Throwable t) {
            tmp.delete();
            return null;
        }
    }

    /** 词条数据 → 纯文字。sametypesequence 给了就按它排，没给就每段前面一个类型字母。 */
    static String render(String sts, byte[] d) throws Exception {
        StringBuilder sb = new StringBuilder();
        int p = 0;
        if (sts != null && sts.length() > 0) {
            for (int i = 0; i < sts.length() && p < d.length; i++) {
                char t = sts.charAt(i);
                boolean last = i == sts.length() - 1;
                int e = last ? d.length : indexOf(d, p);
                if (Character.isUpperCase(t)) { // 二进制段：前 4 字节是长度
                    if (p + 4 > d.length) break;
                    int len = ((d[p] & 255) << 24) | ((d[p + 1] & 255) << 16) | ((d[p + 2] & 255) << 8) | (d[p + 3] & 255);
                    p += 4 + (last ? 0 : len);
                    continue;
                }
                append(sb, t, new String(d, p, Math.max(0, e - p), "UTF-8"));
                p = e + 1;
            }
        } else {
            while (p < d.length) {
                char t = (char) d[p++];
                if (Character.isUpperCase(t)) {
                    if (p + 4 > d.length) break;
                    int len = ((d[p] & 255) << 24) | ((d[p + 1] & 255) << 16) | ((d[p + 2] & 255) << 8) | (d[p + 3] & 255);
                    p += 4 + len;
                    continue;
                }
                int e = indexOf(d, p);
                append(sb, t, new String(d, p, Math.max(0, e - p), "UTF-8"));
                p = e + 1;
            }
        }
        return sb.toString().trim();
    }

    private static int indexOf(byte[] d, int from) {
        for (int i = from; i < d.length; i++) if (d[i] == 0) return i;
        return d.length;
    }

    private static void append(StringBuilder sb, char type, String s) {
        if (type == 'h' || type == 'g' || type == 'x' || type == 'k') s = stripTags(s);
        if (type == 't') s = "[" + s + "]";
        if (s.trim().length() == 0) return;
        if (sb.length() > 0) sb.append('\n');
        sb.append(s.trim());
    }

    static String stripTags(String s) {
        s = s.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>", "\n").replaceAll("(?s)<[^>]*>", "");
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&");
        return s.replaceAll("[ \\t]+\n", "\n").replaceAll("\n{3,}", "\n\n");
    }

    private static byte[] readSome(File f, int max) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) Math.min(f.length(), max)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return n == b.length ? b : java.util.Arrays.copyOf(b, n);
        } finally { in.close(); }
    }
}
