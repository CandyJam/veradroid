package com.veradroid.manager.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 把 TXT / EPUB 读成纯文本（段落之间一个换行）和章节表，给手机上的简易阅读器用。 */
public final class BookText {
    public static final class Chapter {
        public final int offset;
        public final String title;
        Chapter(int offset, String title) { this.offset = offset; this.title = title; }
    }

    public String text = "";
    public final List<Chapter> chapters = new ArrayList<Chapter>();
    public String title = "";

    public static boolean supported(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".txt") || n.endsWith(".epub");
    }

    public static BookText load(File f) throws IOException {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".epub")) return epub(f);
        if (n.endsWith(".txt")) {
            BookText b = new BookText();
            if (f.length() > 64L * 1024 * 1024) throw new IOException("文件太大");
            b.text = cleanLines(decode(readAll(new FileInputStream(f))));
            b.title = stripExt(f.getName());
            b.findTxtChapters();
            return b;
        }
        throw new IOException("手机阅读器只支持 TXT 和 EPUB");
    }

    static String stripExt(String n) { int d = n.lastIndexOf('.'); return d > 0 ? n.substring(0, d) : n; }

    static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) bo.write(b, 0, k);
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    /** UTF-8（含 BOM）/ UTF-16（BOM）/ 否则 GB18030（国内 TXT 最常见）。 */
    public static String decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF)
            return new String(b, 3, b.length - 3, Charset.forName("UTF-8"));
        if (b.length >= 2 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xFE) return new String(b, 2, b.length - 2, Charset.forName("UTF-16LE"));
        if (b.length >= 2 && (b[0] & 0xff) == 0xFE && (b[1] & 0xff) == 0xFF) return new String(b, 2, b.length - 2, Charset.forName("UTF-16BE"));
        try {
            return Charset.forName("UTF-8").newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            try { return new String(b, Charset.forName("GB18030")); } catch (Exception e2) { return new String(b, Charset.forName("ISO-8859-1")); }
        }
    }

    /** 每行去掉首尾空白，去掉空行，统一用 \n。 */
    static String cleanLines(String s) {
        StringBuilder b = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            int j = i;
            while (j < n && s.charAt(j) != '\n' && s.charAt(j) != '\r') j++;
            int a = i, z = j;
            while (a < z && Locator.blank(s.charAt(a))) a++;
            while (z > a && Locator.blank(s.charAt(z - 1))) z--;
            if (z > a) { if (b.length() > 0) b.append('\n'); b.append(s, a, z); }
            i = j + 1;
        }
        return b.toString();
    }

    private static final Pattern TXT_CH = Pattern.compile("^(第[0-9零一二三四五六七八九十百千万两〇]+[章节回卷部篇集].{0,30}|Chapter\\s+\\d+.{0,30}|序章|楔子|尾声|后记|前言)$");

    void findTxtChapters() {
        int i = 0, n = text.length();
        while (i < n) {
            int j = text.indexOf('\n', i);
            if (j < 0) j = n;
            if (j - i <= 40) {
                String line = text.substring(i, j);
                if (TXT_CH.matcher(line).matches()) chapters.add(new Chapter(i, line));
            }
            i = j + 1;
        }
    }

    // ------------------------------------------------------------------ EPUB

    static String entryText(ZipFile z, String name) throws IOException {
        ZipEntry e = z.getEntry(name);
        if (e == null) {
            // 有些 EPUB 的路径大小写和 OPF 里写的不一样
            for (java.util.Enumeration<? extends ZipEntry> it = z.entries(); it.hasMoreElements(); ) {
                ZipEntry x = it.nextElement();
                if (x.getName().equalsIgnoreCase(name)) { e = x; break; }
            }
        }
        if (e == null) return null;
        return decode(readAll(z.getInputStream(e)));
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\s" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE).matcher(tag);
        if (!m.find()) return null;
        return m.group(2) != null ? m.group(2) : m.group(3);
    }

    static String resolve(String base, String href) {
        int hash = href.indexOf('#');
        if (hash >= 0) href = href.substring(0, hash);
        try { href = URLDecoder.decode(href.replace("+", "%2B"), "UTF-8"); } catch (Exception ignored) { }
        String p = href.startsWith("/") ? href.substring(1) : base + href;
        List<String> out = new ArrayList<String>();
        for (String seg : p.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) { if (!out.isEmpty()) out.remove(out.size() - 1); continue; }
            out.add(seg);
        }
        StringBuilder b = new StringBuilder();
        for (String s : out) { if (b.length() > 0) b.append('/'); b.append(s); }
        return b.toString();
    }

    static BookText epub(File f) throws IOException {
        ZipFile z = new ZipFile(f);
        try {
            String container = entryText(z, "META-INF/container.xml");
            String opfPath = null;
            if (container != null) {
                Matcher m = Pattern.compile("<rootfile\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(container);
                while (m.find() && opfPath == null) opfPath = attr(m.group(), "full-path");
            }
            if (opfPath == null) {
                for (java.util.Enumeration<? extends ZipEntry> it = z.entries(); it.hasMoreElements(); ) {
                    ZipEntry x = it.nextElement();
                    if (x.getName().toLowerCase().endsWith(".opf")) { opfPath = x.getName(); break; }
                }
            }
            if (opfPath == null) throw new IOException("EPUB 里找不到目录文件（OPF）");
            String opf = entryText(z, opfPath);
            if (opf == null) throw new IOException("EPUB 目录文件读不出来");
            String base = opfPath.contains("/") ? opfPath.substring(0, opfPath.lastIndexOf('/') + 1) : "";
            Map<String, String> items = new HashMap<String, String>();
            Matcher im = Pattern.compile("<(?:\\w+:)?item\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(opf);
            while (im.find()) {
                String id = attr(im.group(), "id"), href = attr(im.group(), "href");
                if (id != null && href != null) items.put(id, href);
            }
            BookText b = new BookText();
            Matcher tm = Pattern.compile("<dc:title[^>]*>([\\s\\S]*?)</dc:title>", Pattern.CASE_INSENSITIVE).matcher(opf);
            b.title = tm.find() ? entities(tm.group(1).replaceAll("<[^>]+>", "")).trim() : stripExt(f.getName());
            if (b.title.isEmpty()) b.title = stripExt(f.getName());
            StringBuilder all = new StringBuilder();
            Matcher sm = Pattern.compile("<(?:\\w+:)?itemref\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(opf);
            while (sm.find()) {
                String href = items.get(attr(sm.group(), "idref"));
                if (href == null) continue;
                String lh = href.toLowerCase();
                if (!(lh.endsWith("html") || lh.endsWith("htm") || lh.endsWith("xml"))) continue;
                String html = entryText(z, resolve(base, href));
                if (html == null) continue;
                String[] chTitle = new String[1];
                String t = htmlToText(html, chTitle);
                if (t.isEmpty()) continue;
                if (all.length() > 0) all.append('\n');
                int at = all.length();
                all.append(t);
                String ct = chTitle[0];
                if (ct == null || ct.isEmpty()) { int nl = t.indexOf('\n'); ct = nl > 0 && nl <= 40 ? t.substring(0, nl) : (t.length() <= 40 ? t : ""); }
                b.chapters.add(new Chapter(at, ct.isEmpty() ? "第 " + (b.chapters.size() + 1) + " 部分" : ct));
            }
            b.text = all.toString();
            if (b.text.isEmpty()) throw new IOException("这本 EPUB 里没有读得出来的文字");
            return b;
        } finally {
            z.close();
        }
    }

    private static final Pattern BODY = Pattern.compile("<body\\b[^>]*>([\\s\\S]*)</body>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADING = Pattern.compile("<h[1-3]\\b[^>]*>([\\s\\S]*?)</h[1-3]>", Pattern.CASE_INSENSITIVE);

    /** XHTML → 纯文本；chTitle[0] 放第一个 h1–h3 的文字。 */
    public static String htmlToText(String html, String[] chTitle) {
        Matcher bm = BODY.matcher(html);
        String s = bm.find() ? bm.group(1) : html;
        s = s.replaceAll("(?is)<(script|style|head)\\b.*?</\\1>", "");
        s = s.replaceAll("(?s)<!--.*?-->", "");
        s = s.replaceAll("(?is)<rt\\b.*?</rt>", "");       // 注音
        if (chTitle != null) {
            Matcher hm = HEADING.matcher(s);
            if (hm.find()) chTitle[0] = entities(hm.group(1).replaceAll("<[^>]+>", "")).replaceAll("\\s+", " ").trim();
        }
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</?(p|div|h[1-6]|li|tr|blockquote|section|article|dt|dd|pre|table|ul|ol)\\b[^>]*>", "\n");
        s = s.replaceAll("<[^>]+>", "");
        s = entities(s);
        return cleanLines(s);
    }

    static String entities(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            int semi;
            if (c == '&' && (semi = s.indexOf(';', i)) > i && semi - i <= 10) {
                String e = s.substring(i + 1, semi);
                String r = null;
                if (e.startsWith("#x") || e.startsWith("#X")) { try { r = new String(Character.toChars(Integer.parseInt(e.substring(2), 16))); } catch (Exception ignored) { } }
                else if (e.startsWith("#")) { try { r = new String(Character.toChars(Integer.parseInt(e.substring(1)))); } catch (Exception ignored) { } }
                else if (e.equals("amp")) r = "&";
                else if (e.equals("lt")) r = "<";
                else if (e.equals("gt")) r = ">";
                else if (e.equals("quot")) r = "\"";
                else if (e.equals("apos")) r = "'";
                else if (e.equals("nbsp")) r = " ";
                else if (e.equals("mdash")) r = "—";
                else if (e.equals("ndash")) r = "–";
                else if (e.equals("hellip")) r = "…";
                else if (e.equals("ldquo")) r = "“";
                else if (e.equals("rdquo")) r = "”";
                else if (e.equals("lsquo")) r = "‘";
                else if (e.equals("rsquo")) r = "’";
                if (r != null) { b.append(r); i = semi + 1; continue; }
            }
            b.append(c);
            i++;
        }
        return b.toString();
    }

    /** offset 所在章节的标题（没有章节表返回 ""）。 */
    public String chapterAt(int offset) {
        String t = "";
        for (Chapter c : chapters) { if (c.offset <= offset) t = c.title; else break; }
        return t;
    }
}
