package com.veradroid.manager.core;

/**
 * 按 Kindle 给的 snippet / percent 在手机这边的正文里找到同一处（docs/progress-sync.md）：
 * 先在 percent 附近找 snippet，找不到再全书找（取离 percent 最近的一处），都找不到才按 percent。
 * 比较时去掉所有空白（Kindle 的 snippet 去掉了换行，两边排版的空格也可能不同）。
 */
public final class Locator {
    public static final int SNIPPET_LEN = 40;

    public static final String BY_SNIPPET = "snippet", BY_PARTIAL = "partial", BY_PERCENT = "percent";

    public static final class Result {
        public final int offset;
        public final String how;
        Result(int offset, String how) { this.offset = offset; this.how = how; }
        @Override public String toString() { return how + "@" + offset; }
    }

    private Locator() { }

    static boolean blank(char c) {
        return Character.isWhitespace(c) || c == '　' || c == ' ' || c == '﻿' || c == '​';
    }

    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (!blank(c)) b.append(c); }
        return b.toString();
    }

    public static Result locate(String text, String snippet, double percent) {
        int len = text == null ? 0 : text.length();
        if (len == 0) return new Result(0, BY_PERCENT);
        if (Double.isNaN(percent) || percent < 0) percent = 0;
        if (percent > 1) percent = 1;
        int target = (int) Math.min(len - 1, Math.round(percent * len));
        String ns = normalize(snippet);
        if (ns.length() >= 4) {
            // 去掉空白后的正文和“去空白后第 k 个字在原文的位置”
            int[] map = new int[len];
            StringBuilder nb = new StringBuilder(len);
            for (int i = 0; i < len; i++) {
                char c = text.charAt(i);
                if (!blank(c)) { map[nb.length()] = i; nb.append(c); }
            }
            String nt = nb.toString();
            int nTarget = lowerBound(map, nt.length(), target);
            int hit = nearest(nt, ns, nTarget);
            if (hit >= 0) return new Result(map[hit], BY_SNIPPET);
            // 两边分段 / 标点处理不同时，前半或后半可能还对得上
            int part = Math.min(16, ns.length() / 2);
            if (part >= 6) {
                String head = ns.substring(0, part);
                hit = nearest(nt, head, nTarget);
                if (hit >= 0) return new Result(map[hit], BY_PARTIAL);
                String tail = ns.substring(ns.length() - part);
                int back = ns.length() - part;
                hit = nearest(nt, tail, nTarget + back);
                if (hit >= 0) return new Result(map[Math.max(0, hit - back)], BY_PARTIAL);
            }
        }
        return new Result(target, BY_PERCENT);
    }

    /** 第一个 map[k] >= target 的 k。 */
    private static int lowerBound(int[] map, int n, int target) {
        int lo = 0, hi = n;
        while (lo < hi) { int m = (lo + hi) >>> 1; if (map[m] < target) lo = m + 1; else hi = m; }
        return Math.min(lo, Math.max(0, n - 1));
    }

    /** needle 在 hay 里离 target 最近的一处，没有返回 -1。 */
    static int nearest(String hay, String needle, int target) {
        int best = -1;
        long bestD = Long.MAX_VALUE;
        int from = 0;
        while (true) {
            int k = hay.indexOf(needle, from);
            if (k < 0) break;
            long d = Math.abs((long) k - target);
            if (d < bestD) { bestD = d; best = k; }
            if (k > target) break;      // 再往后只会更远
            from = k + 1;
        }
        return best;
    }

    /** 当前位置往后约 40 个字（去掉换行），写进 inbox 给 Kindle 定位用。 */
    public static String snippetAt(String text, int offset) {
        if (text == null) return "";
        offset = Math.max(0, Math.min(offset, text.length()));
        StringBuilder b = new StringBuilder();
        for (int i = offset; i < text.length() && b.length() < SNIPPET_LEN; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') continue;
            if (b.length() == 0 && blank(c)) continue;
            b.append(c);
        }
        return b.toString().trim();
    }
}
