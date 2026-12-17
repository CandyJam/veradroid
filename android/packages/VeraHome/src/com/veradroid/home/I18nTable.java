package com.veradroid.home;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 界面文字查表（纯 Java，JVM 测试见 tests-jvm/.../I18nTableTest.java，方案见 docs/i18n.md）。
 *
 * 词条文件一行一条：中文原文 TAB 译文；“\n”“\t”“\\”是转义；# 开头是注释。
 * 原文里的 {0} {1} … 是变量（“已下载 {0} 本”），译文里按编号放回去；捕获到的变量本身是词条的话也翻译。
 * 查找顺序：精确 → 去掉首尾空白再查 → 句式 → 按换行 / “ · ” / “：”切开逐段查（每段都查到才算）→ 备用表（日文缺的用英文）→ 查不到返回 null。
 */
final class I18nTable {
    private final HashMap<String, String> exact = new HashMap<String, String>();
    /** 句式按第一个字面字符分桶（以变量开头的放在 KEY_WILD 桶），省得每次都把所有句式试一遍。 */
    private final HashMap<Character, List<Pat>> pats = new HashMap<Character, List<Pat>>();
    private static final Character KEY_WILD = '\0';
    private final HashMap<String, String> cache = new HashMap<String, String>();
    private static final String MISS = new String("\u0000miss");
    I18nTable fallback;
    /** 切开“标签：值”后拼回去用的冒号（英文 ": "，日文保留全角“：”）。 */
    String colon = ": ";

    private static final class Pat {
        final Pattern re; final int[] order; final String out;
        Pat(Pattern re, int[] order, String out) { this.re = re; this.order = order; this.out = out; }
    }

    private static final Pattern PH = Pattern.compile("\\{(\\d)\\}");

    int size() { return exact.size() + patternCount(); }

    int patternCount() { int n = 0; for (List<Pat> l : pats.values()) n += l.size(); return n; }

    void load(Reader r) throws IOException {
        BufferedReader br = new BufferedReader(r);
        String line;
        while ((line = br.readLine()) != null) {
            if (line.length() == 0 || line.charAt(0) == '#') continue;
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab == line.length() - 1) continue;
            put(unescape(line.substring(0, tab)), unescape(line.substring(tab + 1)));
        }
    }

    void put(String zh, String tr) {
        if (zh == null || tr == null || zh.length() == 0 || tr.length() == 0) return;
        cache.clear();
        Matcher m = PH.matcher(zh);
        if (!m.find()) { exact.put(zh, tr); return; }
        StringBuilder re = new StringBuilder("^");
        List<Integer> order = new ArrayList<Integer>();
        int last = 0;
        m.reset();
        Character key = null;
        while (m.find()) {
            String lit = zh.substring(last, m.start());
            if (lit.length() > 0) { re.append(Pattern.quote(lit)); if (key == null) key = lit.charAt(0); }
            else if (key == null) key = KEY_WILD;
            re.append("(.+?)");
            order.add(m.group(1).charAt(0) - '0');
            last = m.end();
        }
        String tail = zh.substring(last);
        if (tail.length() > 0) re.append(Pattern.quote(tail));
        re.append('$');
        int[] o = new int[order.size()];
        for (int i = 0; i < o.length; i++) o[i] = order.get(i);
        List<Pat> l = pats.get(key);
        if (l == null) { l = new ArrayList<Pat>(); pats.put(key, l); }
        l.add(new Pat(Pattern.compile(re.toString(), Pattern.DOTALL), o, tr));
    }

    /** 译文；查不到返回 null。 */
    synchronized String lookup(String s) {
        if (s == null || s.length() == 0) return null;
        String c = cache.get(s);
        if (c != null) return c == MISS ? null : c;
        String r = find(s, 0);
        if (r == null && fallback != null) r = fallback.lookup(s);
        if (cache.size() > 4000) cache.clear();
        cache.put(s, r == null ? MISS : r);
        return r;
    }

    static boolean hasCjk(String s) {
        for (int i = 0, n = s.length(); i < n; i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x4e00 && ch <= 0x9fff) || (ch >= 0x3400 && ch <= 0x4dbf) || (ch >= 0x3000 && ch <= 0x303f) || (ch >= 0xff01 && ch <= 0xff5e)) return true;
        }
        return false;
    }

    private String find(String s, int depth) {
        String r = exact.get(s);
        if (r != null) return r;
        if (!hasCjk(s)) return s;   // 数字、英文、符号：原样
        if (depth > 3) return null;
        // 首尾空白和分隔点（“  设置 ”“ · 已复习”）
        int a = 0, b = s.length();
        while (a < b && edge(s.charAt(a))) a++;
        while (b > a && edge(s.charAt(b - 1))) b--;
        if (a > 0 || b < s.length()) {
            String core = find(s.substring(a, b), depth + 1);
            return core == null ? null : s.substring(0, a) + core + s.substring(b);
        }
        // 句式：变量里有中文却翻不出来（可能是书名、文件名，也可能是没收的词条）时先记着，切段能整句翻出来就用切段的
        String partial = null;
        r = pattern(s, depth);
        if (r != null) {
            if (!partialFlag) return r;
            partial = r;
        }
        r = split(s, "\n", depth);
        if (r != null) return r;
        r = split(s, " · ", depth);
        if (r != null) return r;
        r = split(s, "：", depth);   // “Wi-Fi：已连接”这种标签加值
        if (r != null) return r.replace("：", colon);
        return partial;
    }

    private static boolean edge(char ch) { return Character.isWhitespace(ch) || ch == '·'; }

    /** 最近一次 pattern() 有没有中文变量没翻出来（只在 lookup 的同步块里用）。 */
    private boolean partialFlag;

    private String pattern(String s, int depth) {
        String r = tryPats(pats.get(s.charAt(0)), s, depth);
        return r != null ? r : tryPats(pats.get(KEY_WILD), s, depth);
    }

    private String tryPats(List<Pat> l, String s, int depth) {
        if (l == null) return null;
        for (int i = 0, n = l.size(); i < n; i++) {
            Pat p = l.get(i);
            Matcher m = p.re.matcher(s);
            if (!m.matches()) continue;
            String out = p.out;
            boolean part = false;
            for (int g = 0; g < p.order.length; g++) {
                String v = m.group(g + 1);
                String tv = find(v, depth + 1);
                if (tv == null && hasCjk(v)) part = true;
                out = out.replace("{" + p.order[g] + "}", tv != null ? tv : v);
            }
            partialFlag = part;
            return out;
        }
        return null;
    }

    private String split(String s, String sep, int depth) {
        if (s.indexOf(sep) < 0) return null;
        String[] parts = s.split(Pattern.quote(sep), -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(sep);
            String p = parts[i];
            if (p.length() == 0) continue;
            String t = find(p, depth + 1);
            if (t == null) return null;
            sb.append(t);
        }
        return sb.toString();
    }

    static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else b.append(ch);
        }
        return b.toString();
    }
}
