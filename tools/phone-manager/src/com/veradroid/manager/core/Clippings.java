package com.veradroid.manager.core;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kindle 原生标注文件 documents/My Clippings.txt → 每本书一个 Markdown。
 * 格式：每条之间用一行 "=========="；第 1 行 "书名 (作者)"，第 2 行 "- Your Highlight on page 12 | Location 123-125 | Added on …"
 * （中文固件："- 您在第 12 页（位置 #123-125）的标注 | 添加于 2024年1月2日星期二 下午3:04:05"），空一行后是正文。
 */
public final class Clippings {
    public static final String HIGHLIGHT = "highlight", NOTE = "note", BOOKMARK = "bookmark";

    public static final class Clip {
        public String title = "", author = "", kind = HIGHLIGHT, page = "", location = "", added = "", text = "";
        /** 附在这条标注下面的笔记 */
        public String note = "";
        public int locStart() { return firstInt(location); }
        public int locEnd() { int d = location.indexOf('-'); return d >= 0 ? firstInt(location.substring(d + 1)) : firstInt(location); }
    }

    public static final class Book {
        public final String title, author;
        public final List<Clip> clips = new ArrayList<Clip>();
        Book(String t, String a) { title = t; author = a; }
        public int count(String kind) {
            int n = 0;
            for (Clip c : clips) { if (kind.equals(c.kind)) n++; if (NOTE.equals(kind) && HIGHLIGHT.equals(c.kind) && !c.note.isEmpty()) n++; }
            return n;
        }
    }

    private Clippings() { }

    static int firstInt(String s) {
        Matcher m = Pattern.compile("\\d+").matcher(s == null ? "" : s);
        if (!m.find()) return -1;
        try { return Integer.parseInt(m.group()); } catch (NumberFormatException e) { return -1; }
    }

    /** 文件字节 → 文本（UTF-8，去 BOM；不是 UTF-8 时按 TextEncoding 识别） */
    public static String decode(byte[] b) {
        String cs = TextEncoding.detect(b, b.length);
        return TextEncoding.decode(b, cs);
    }

    private static final Pattern PAGE = Pattern.compile("(?i)(?:\\bpage\\s+([0-9ivxlcdm]+(?:-[0-9ivxlcdm]+)?)|第\\s*([0-9ivxlcdm]+(?:-[0-9ivxlcdm]+)?)\\s*页)");
    private static final Pattern LOC = Pattern.compile("(?i)(?:\\blocation\\s+|\\bloc\\.\\s*|位置\\s*#?\\s*)([0-9]+(?:-[0-9]+)?)");
    private static final Pattern ADDED = Pattern.compile("(?i)(?:added on|添加于)[\\s:：]*(.+)$");

    public static List<Clip> parse(String s) {
        List<Clip> r = new ArrayList<Clip>();
        if (s == null) return r;
        s = s.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        for (String block : s.split("\n=+\\s*(?:\n|$)")) {
            String[] lines = block.split("\n", -1);
            int i = 0;
            while (i < lines.length && lines[i].trim().isEmpty()) i++;
            if (i + 1 >= lines.length) continue;
            String head = lines[i].trim(), meta = lines[i + 1].trim();
            if (head.startsWith("=")) continue;
            if (!meta.startsWith("-")) continue;
            Clip c = new Clip();
            String[] ta = splitTitle(head);
            c.title = ta[0];
            c.author = ta[1];
            String ml = meta.toLowerCase();
            if (ml.contains("bookmark") || meta.contains("书签")) c.kind = BOOKMARK;
            else if (ml.contains("note") || meta.contains("笔记")) c.kind = NOTE;
            else c.kind = HIGHLIGHT;
            Matcher m = PAGE.matcher(meta);
            if (m.find()) c.page = m.group(1) != null ? m.group(1) : m.group(2);
            m = LOC.matcher(meta);
            if (m.find()) c.location = m.group(1);
            for (String seg : meta.split("\\|")) { Matcher a = ADDED.matcher(seg.trim()); if (a.find()) { c.added = a.group(1).trim(); break; } }
            StringBuilder t = new StringBuilder();
            for (int k = i + 2; k < lines.length; k++) {
                if (t.length() > 0) t.append('\n');
                t.append(lines[k]);
            }
            c.text = t.toString().trim();
            r.add(c);
        }
        return r;
    }

    /** "书名 (作者)" / "书名（作者）" → {书名, 作者} */
    static String[] splitTitle(String h) {
        h = h.trim();
        char last = h.isEmpty() ? 0 : h.charAt(h.length() - 1);
        if (last == ')' || last == '）') {
            int depth = 0;
            for (int i = h.length() - 1; i >= 0; i--) {
                char ch = h.charAt(i);
                if (ch == ')' || ch == '）') depth++;
                else if (ch == '(' || ch == '（') {
                    depth--;
                    if (depth == 0) {
                        String t = h.substring(0, i).trim();
                        String a = h.substring(i + 1, h.length() - 1).trim();
                        if (!t.isEmpty()) return new String[] { t, a };
                        break;
                    }
                }
            }
        }
        return new String[] { h, "" };
    }

    /** 按书分组；去掉重复（改过的标注 Kindle 会再记一条）；笔记挂到位置对得上的标注下面。书签不要。 */
    public static List<Book> books(List<Clip> clips) {
        Map<String, Book> m = new LinkedHashMap<String, Book>();
        for (Clip c : clips) {
            if (BOOKMARK.equals(c.kind)) continue;
            if (c.text.isEmpty()) continue;
            String k = c.title + "\u0000" + c.author;
            Book b = m.get(k);
            if (b == null) { b = new Book(c.title, c.author); m.put(k, b); }
            if (NOTE.equals(c.kind)) {
                Clip host = null;
                for (int i = b.clips.size() - 1; i >= 0 && i >= b.clips.size() - 3; i--) {
                    Clip h = b.clips.get(i);
                    if (HIGHLIGHT.equals(h.kind) && h.note.isEmpty() && c.locStart() >= 0 && h.locStart() >= 0 && c.locStart() >= h.locStart() && c.locStart() <= h.locEnd()) { host = h; break; }
                }
                if (host != null) { host.note = c.text; continue; }
                b.clips.add(c);
                continue;
            }
            // 同一位置重复记（改了范围 / 重复导出）：新的盖掉旧的
            boolean replaced = false;
            for (int i = b.clips.size() - 1; i >= 0; i--) {
                Clip o = b.clips.get(i);
                if (!HIGHLIGHT.equals(o.kind)) continue;
                if (o.text.equals(c.text) || (!o.location.isEmpty() && o.locStart() == c.locStart() && (o.text.contains(c.text) || c.text.contains(o.text)))) {
                    c.note = o.note;
                    b.clips.set(i, c);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) b.clips.add(c);
        }
        return new ArrayList<Book>(m.values());
    }

    public static String where(Clip c) {
        StringBuilder w = new StringBuilder();
        if (!c.page.isEmpty()) w.append("第 ").append(c.page).append(" 页");
        if (!c.location.isEmpty()) { if (w.length() > 0) w.append(" · "); w.append("位置 ").append(c.location); }
        if (!c.added.isEmpty()) { if (w.length() > 0) w.append(" · "); w.append(c.added); }
        return w.toString();
    }

    public static String markdown(Book b, String exportedAt) {
        StringBuilder s = new StringBuilder();
        s.append("# ").append(b.title).append("\n\n");
        if (!b.author.isEmpty()) s.append("作者：").append(b.author).append("\n\n");
        s.append("标注 ").append(b.count(HIGHLIGHT)).append(" 条，笔记 ").append(b.count(NOTE)).append(" 条");
        if (exportedAt != null && !exportedAt.isEmpty()) s.append("，导出于 ").append(exportedAt);
        s.append("\n");
        for (Clip c : b.clips) {
            s.append("\n---\n\n");
            if (NOTE.equals(c.kind)) {
                s.append("**笔记：** ").append(c.text.replace("\n", "  \n")).append("\n");
            } else {
                for (String line : c.text.split("\n")) s.append("> ").append(line).append("\n");
                if (!c.note.isEmpty()) s.append("\n**笔记：** ").append(c.note.replace("\n", "  \n")).append("\n");
            }
            String w = where(c);
            if (!w.isEmpty()) s.append("\n*").append(w).append("*\n");
        }
        return s.toString();
    }

    /** Markdown 文件名：书名.md（去掉不能当文件名的字符） */
    public static String fileName(Book b) { return KPaths.safeName(b.title, "未命名") + ".md"; }

    static final Charset UTF8 = Charset.forName("UTF-8");
}
