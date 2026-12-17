package com.veradroid.home;

import java.io.StringReader;

/** 界面文字查表（I18nTable）：精确、首尾空白、句式和变量、拼接长句切段、日文缺词回落英文、转义、非中文原样。 */
public class I18nTableTest {
    static int fails;
    static void eq(Object a, Object b, String what) { if (a == null ? b != null : !a.equals(b)) { fails++; System.out.println("FAIL " + what + ": [" + a + "] != [" + b + "]"); } }

    public static void main(String[] args) throws Exception {
        I18nTable en = new I18nTable();
        en.load(new StringReader("# comment\n设置\tSettings\n返回 Kindle\tBack to Kindle\n已下载 {0} 本\t{0} books downloaded\n"
                + "打开 {0}\tOpen {0}\n{0} 和 {1}\t{1} and {0}\n第一行\\n第二行\tLine one\\nLine two\n资深\tAdvanced\n全部自定义项都开放\tAll options unlocked\n"
                + "Wi-Fi\tWi-Fi\n已连接\tConnected\n坏行没有译文\n\t空键\n"));
        eq(en.lookup("设置"), "Settings", "exact");
        eq(en.lookup("  设置 "), "  Settings ", "trim keeps spaces");
        eq(en.lookup("已下载 12 本"), "12 books downloaded", "pattern");
        eq(en.lookup("打开 设置"), "Open Settings", "captured group translated");
        eq(en.lookup("甲 和 乙"), "乙 and 甲", "reordered placeholders, untranslated groups kept");
        eq(en.lookup("第一行\n第二行"), "Line one\nLine two", "escaped newline in key");
        eq(en.lookup("设置\n\n返回 Kindle"), "Settings\n\nBack to Kindle", "split by newline");
        eq(en.lookup("资深 · 全部自定义项都开放"), "Advanced · All options unlocked", "split by dot");
        eq(en.lookup("Wi-Fi：已连接"), "Wi-Fi: Connected", "label：value");
        eq(en.lookup("设置\n没有这条"), null, "one part missing -> null");
        eq(en.lookup("没有这条"), null, "missing");
        eq(en.lookup("abc 123"), "abc 123", "non-Chinese unchanged");
        eq(en.lookup(""), null, "empty");
        eq(en.lookup("坏行没有译文"), null, "bad line ignored");
        eq(en.lookup("已下载 3 本"), "3 books downloaded", "cache does not break patterns");
        eq(en.lookup("已下载 3 本"), "3 books downloaded", "cached");
        en.load(new StringReader("共 {0} 个{1}\t{0} in total{1}\n已复习\treviewed\n当前：{0}\tNow: {0}\n"));
        eq(en.lookup("共 5 个 · 已复习"), "5 in total · reviewed", "group with leading dot");
        eq(en.lookup("当前：三体"), "Now: 三体", "untranslatable group (book title) kept");
        eq(en.lookup("设置 · 资深"), "Settings · Advanced", "split after pattern miss");

        I18nTable ja = new I18nTable();
        ja.colon = "：";
        ja.load(new StringReader("设置\t設定\nWi-Fi\tWi-Fi\n已连接\t接続済み\n"));
        ja.fallback = en;
        eq(ja.lookup("设置"), "設定", "ja exact");
        eq(ja.lookup("返回 Kindle"), "Back to Kindle", "ja falls back to en");
        eq(ja.lookup("Wi-Fi：已连接"), "Wi-Fi：接続済み", "ja keeps full-width colon");
        eq(I18nTable.unescape("a\\\\b\\tc"), "a\\b\tc", "unescape");
        if (fails == 0) System.out.println("I18nTableTest: ok"); else System.exit(1);
    }
}
