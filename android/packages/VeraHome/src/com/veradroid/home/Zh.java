package com.veradroid.home;

import android.content.Context;
import android.text.SpannableStringBuilder;

import java.io.InputStream;

/**
 * 阅读器的简繁转换：逐字查表（字表来自 OpenCC 的 STCharacters / TSCharacters，Apache 2.0，assets/zh_st.txt、zh_ts.txt，
 * 每两个字一组：原字 + 转换后的字，只收一对一、都在 BMP 里的字）。
 * 一个字换一个字，文字长度不变：分页、书签、阅读进度、笔记的位置都不受影响。
 */
final class Zh {
    static final int OFF = 0, TO_TRAD = 1, TO_SIMP = 2;
    static final String[] LABELS = { "原文", "简→繁", "繁→简" };
    private static char[] st, ts;   // 65536 个槽位：0 = 不转换

    private Zh() { }

    private static char[] load(Context c, String name) {
        char[] m = new char[65536];
        InputStream in = null;
        try {
            in = c.getAssets().open(name);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            String s = new String(bo.toByteArray(), "UTF-8");
            for (int i = 0; i + 1 < s.length(); i += 2) m[s.charAt(i)] = s.charAt(i + 1);
        } catch (Throwable ignored) {
        } finally { try { if (in != null) in.close(); } catch (Throwable ignored) { } }
        return m;
    }

    private static synchronized char[] table(Context c, int mode) {
        if (mode == TO_TRAD) { if (st == null) st = load(c, "zh_st.txt"); return st; }
        if (ts == null) ts = load(c, "zh_ts.txt");
        return ts;
    }

    /** 按 mode 转换；有样式的文字（首行缩进等）原地替换字符，样式保留。 */
    static CharSequence convert(Context c, CharSequence t, int mode) {
        if (t == null || mode == OFF || t.length() == 0) return t;
        char[] m = table(c, mode);
        int n = t.length();
        if (t instanceof android.text.Spanned) {
            SpannableStringBuilder sb = null;
            for (int i = 0; i < n; i++) {
                char r = m[t.charAt(i)];
                if (r == 0) continue;
                if (sb == null) sb = new SpannableStringBuilder(t);
                sb.replace(i, i + 1, String.valueOf(r));
            }
            return sb == null ? t : sb;
        }
        char[] a = null;
        for (int i = 0; i < n; i++) {
            char r = m[t.charAt(i)];
            if (r == 0) continue;
            if (a == null) a = t.toString().toCharArray();
            a[i] = r;
        }
        return a == null ? t : new String(a);
    }

    static String convert(Context c, String t, int mode) {
        CharSequence r = convert(c, (CharSequence) t, mode);
        return r == null ? null : r.toString();
    }
}
