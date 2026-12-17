import com.veradroid.manager.core.BookKey;
import com.veradroid.manager.core.BookText;
import com.veradroid.manager.core.Installer;
import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.Locator;
import com.veradroid.manager.core.Progress;
import com.veradroid.manager.core.UsbKind;
import com.veradroid.manager.core.BackupManifest;
import com.veradroid.manager.core.BookTools;
import com.veradroid.manager.core.Clippings;
import com.veradroid.manager.core.Health;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;
import com.veradroid.manager.core.SaverMaker;
import com.veradroid.manager.core.StarDict;
import com.veradroid.manager.core.TextEncoding;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 纯 Java 核心逻辑的单元测试（不依赖 JUnit）：javac -d out src/.../core/*.java tests/CoreTest.java && java -cp out CoreTest */
public class CoreTest {
    static int pass, fail;

    static void eq(String what, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) pass++; else { fail++; System.out.println("FAIL " + what + "\n  want: " + want + "\n  got:  " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    public static void main(String[] a) throws Exception {
        json();
        bookKey();
        locator();
        progress();
        installer();
        usb();
        bookText();
        jailbreak();
        kpaths();
        health();
        clippings();
        encoding();
        stardict();
        saver();
        backup();
        bookTools();
        System.out.println("CoreTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    static void json() {
        Object v = Json.parse("{\"a\":1,\"b\":[true,false,null,\"x\\n\\u4e2d\"],\"c\":0.4215,\"d\":-3e2}");
        Map<String, Object> m = Json.obj(v);
        eq("json long", 1L, m.get("a"));
        eq("json dbl", 0.4215, m.get("c"));
        eq("json exp", -300.0, m.get("d"));
        eq("json str", "x\n中", Json.arr(m.get("b")).get(3));
        String w = Json.write(m);
        eq("json roundtrip", w, Json.write(Json.parse(w)));
        eq("json write escapes", "{\"k\":\"a\\\"b\\\\c\\n\"}", Json.write(Json.map("k", "a\"b\\c\n")));
        boolean threw = false;
        try { Json.parse("{\"a\":1,}"); } catch (IllegalArgumentException e) { threw = true; }
        yes("json rejects trailing comma", threw);
        eq("json bom", 5L, Json.parse("﻿5"));
    }

    static void bookKey() throws Exception {
        byte[] d = new byte[100000];
        for (int i = 0; i < d.length; i++) d[i] = (byte) (i % 251);
        eq("key 100000", "s100000-fefb71740a82b94a", BookKey.of(new ByteArrayInputStream(d), d.length));
        eq("key small", "s5-aaf4c61ddcc5e8a2", BookKey.of(new ByteArrayInputStream("hello".getBytes("UTF-8")), 5));
        // 只看前 64 KiB：后面变了 key 的哈希部分不变，大小部分变
        byte[] d2 = d.clone();
        d2[90000] = 1;
        eq("key ignores tail", BookKey.of(new ByteArrayInputStream(d), d.length), BookKey.of(new ByteArrayInputStream(d2), d2.length));
        File f = File.createTempFile("bookkey", ".bin");
        FileOutputStream fo = new FileOutputStream(f);
        fo.write(d);
        fo.close();
        eq("key file", "s100000-fefb71740a82b94a", BookKey.of(f));
        f.delete();
    }

    static String sampleText() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400; i++) b.append("第").append(i).append("段：这是一段普通的文字，用来测试定位。\n");
        return b.toString();
    }

    static void locator() {
        String t = sampleText();
        int at = t.indexOf("第250段");
        String snip = Locator.snippetAt(t, at);
        yes("snippet no newline", snip.indexOf('\n') < 0);
        eq("snippet len", Locator.SNIPPET_LEN, snip.length());
        // 精确：snippet 跨段（去掉了换行），percent 稍有偏差
        Locator.Result r = Locator.locate(t, snip, at / (double) t.length() + 0.03);
        eq("locate exact", at, r.offset);
        eq("locate how", Locator.BY_SNIPPET, r.how);
        // snippet 里多了 / 少了空格
        r = Locator.locate(t, " 第250段： 这是一段 普通的文字", 0.1);
        eq("locate whitespace-insensitive", at, r.offset);
        // 文中多处相同内容：取离 percent 最近的
        String rep = "重复的句子在这里出现。\n";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) sb.append("段落").append(i).append(i % 10 == 0 ? rep : "无关内容无关内容。\n");
        String t2 = sb.toString();
        int third = -1, from = 0;
        for (int k = 0; k < 6; k++) { third = t2.indexOf(rep, from); from = third + 1; }   // 第 6 次出现（第 50 段）
        r = Locator.locate(t2, rep, third / (double) t2.length());
        eq("locate nearest of duplicates", third, r.offset);
        // 找不到：退回 percent
        r = Locator.locate(t, "完全不存在的一段话完全不存在的一段话", 0.5);
        eq("locate fallback how", Locator.BY_PERCENT, r.how);
        eq("locate fallback offset", (int) Math.round(0.5 * t.length()), r.offset);
        // 前半段对得上（后半段两边不同）
        r = Locator.locate(t, "第120段：这是一段普通的文字，用来XXXXXXXXXXXXXXXXXXXXXXXXXX", 0.3);
        eq("locate partial", t.indexOf("第120段"), r.offset);
        eq("locate partial how", Locator.BY_PARTIAL, r.how);
        // 后半段对得上
        String tailOnly = "YYYYYYYYYYYYYYYYYY" + Locator.snippetAt(t, t.indexOf("第77段") + 3).substring(0, 22);
        r = Locator.locate(t, tailOnly, 0.2);
        yes("locate tail-partial near", Math.abs(r.offset - (t.indexOf("第77段") + 3 - 18)) <= 20);
        // 空正文、越界 percent
        eq("locate empty", 0, Locator.locate("", "abc", 0.5).offset);
        eq("locate pct>1", t.length() - 1, Locator.locate(t, "", 3).offset);
        // 短 snippet 不用
        eq("locate short snippet ignored", Locator.BY_PERCENT, Locator.locate(t, "第", 0.2).how);
    }

    static final String SPEC_JSON = "{\n  \"v\": 1,\n  \"device\": \"VeraDroid 2.0.102 (pw6)\",\n  \"updated\": 1797100000000,\n  \"books\": [\n    {\n"
        + "      \"key\": \"s123456-1a2b3c4d5e6f7a8b\",\n      \"name\": \"三体.epub\",\n      \"path\": \"/data/media/0/Books/三体.epub\",\n      \"size\": 123456,\n"
        + "      \"title\": \"三体\",\n      \"percent\": 0.4215,\n      \"chapter\": 12,\n      \"offset\": 3456,\n      \"chapterTitle\": \"第十二章\",\n"
        + "      \"snippet\": \"阅读位置后面的约 40 个字（去掉换行）\",\n      \"ts\": 1797100000000\n    },\n"
        + "    {\"key\":\"s9-aaaa\",\"name\":\"a.txt\",\"path\":\"/data/media/0/KindleLibrary/sub/a.txt\",\"percent\":0.1,\"ts\":5},\n"
        + "    {\"key\":\"s9-aaaa\",\"name\":\"a.txt\",\"path\":\"/data/media/0/KindleLibrary/sub/a.txt\",\"percent\":0.2,\"ts\":9},\n"
        + "    {\"name\":\"nokey.txt\",\"ts\":1}\n  ]\n}";

    static void progress() {
        Progress.Doc d = Progress.parse(SPEC_JSON);
        eq("progress device", "VeraDroid 2.0.102 (pw6)", d.device);
        eq("progress count (dedupe + drop keyless)", 2, d.books.size());
        Progress.Entry e = d.books.get(0);
        eq("progress newest first", "s123456-1a2b3c4d5e6f7a8b", e.key);
        eq("progress title", "三体", e.displayTitle());
        eq("progress pct", 42, e.percentInt());
        eq("progress chapterTitle", "第十二章", e.chapterTitle);
        eq("progress chapter", 12, e.chapter);
        Progress.Entry a = d.books.get(1);
        eq("progress dedupe keeps newest ts", 0.2, a.percent);
        eq("progress displayTitle from name", "a", a.displayTitle());
        eq("percentText", "42.2%", Progress.percentText(0.4215));
        eq("percentText none", "—", Progress.percentText(-1));

        String[] w = Progress.locateFile("/data/media/0/KindleLibrary/sub/a.txt");
        eq("locate kindle root", "kindle", w[0]);
        eq("locate kindle rel", "sub/a.txt", w[1]);
        w = Progress.locateFile("/data/media/0/Books/三体.epub");
        eq("locate sdcard root", "sdcard", w[0]);
        eq("locate sdcard rel", "Books/三体.epub", w[1]);
        w = Progress.locateFile("/storage/emulated/0/KindleLibrary/x.epub");
        eq("locate storage kindle", "kindle", w[0]);
        eq("locate unknown", null, Progress.locateFile("/system/x"));

        List<Map<String, Object>> es = new ArrayList<Map<String, Object>>();
        es.add(Progress.inboxEntry("s1-ab", "x.txt", "X", 0.123456, "片段", 100));
        String j = Progress.inboxJson(es, "phone", 200);
        Map<String, Object> m = Json.obj(Json.parse(j));
        eq("inbox source", "phone", m.get("source"));
        eq("inbox v", 1L, m.get("v"));
        Map<String, Object> b0 = Json.obj(Json.arr(m.get("books")).get(0));
        eq("inbox key", "s1-ab", b0.get("key"));
        eq("inbox ts", 100L, b0.get("ts"));
        eq("inbox pct rounded", 0.1235, b0.get("percent"));
        eq("inbox snippet", "片段", b0.get("snippet"));
        // VeraHome 用 progress 的解析器读 inbox 也要能读
        Progress.Doc back = Progress.parse(j);
        eq("inbox parses as progress", "s1-ab", back.books.get(0).key);
        eq("inbox name", "phone-200.json", Progress.inboxName(200));
        eq("inbox tmp", "phone-200.tmp", Progress.inboxTmpName(200));
        boolean threw = false;
        StringBuilder big = new StringBuilder("\"");
        for (int i = 0; i < Progress.MAX_BYTES; i++) big.append('a');
        try { Progress.parse(big.append('"').toString()); } catch (IllegalArgumentException ex) { threw = true; }
        yes("progress rejects > 1 MiB", threw);
    }

    static Installer.Model model(String prefix) {
        for (Installer.Model m : Installer.MODELS) if (m.name.startsWith(prefix)) return m;
        throw new RuntimeException("no model " + prefix);
    }

    static void installer() throws Exception {
        eq("models", 9, Installer.MODELS.size());
        Installer.Plan p = Installer.plan(model("Paperwhite 6"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("pw6 zip", "https://veradroid.wenjin.jp/VeraDroid.zip", p.zipUrl);
        eq("pw6 script", "VeraDroid.sh", p.script);
        eq("pw6 version url", "https://veradroid.wenjin.jp/static/bootstrap.json", p.versionUrl);
        p = Installer.plan(model("Colorsoft"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("colorsoft uses pw6 script", "VeraDroid.sh", p.script);
        p = Installer.plan(model("Paperwhite 7"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("pw7 uses pw6 script", "VeraDroid.sh", p.script);
        p = Installer.plan(model("Paperwhite 5"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("pw5 zip", "https://veradroid.wenjin.jp/static/VeraDroid-Experimental.zip", p.zipUrl);
        eq("pw5 script", "VeraDroid-Experimental.sh", p.script);
        eq("pw5 version", "https://veradroid.wenjin.jp/static/bootstrap-k49.json", p.versionUrl);
        p = Installer.plan(model("入门款 2022"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("kt6 script", "VeraDroid-Experimental.sh", p.script);
        p = Installer.plan(model("Scribe（"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("scribe script", "VeraDroid-Experimental.sh", p.script);
        p = Installer.plan(model("Paperwhite 4"), Installer.Edition.FULL, Installer.Action.INSTALL);
        eq("pw4 zip", "https://veradroid.wenjin.jp/static/VeraDroid-Legacy.zip", p.zipUrl);
        eq("pw4 script", "VeraDroid-Legacy.sh", p.script);
        eq("pw4 is usb", false, p.model.mtp);
        p = Installer.plan(model("Oasis"), Installer.Edition.FULL, Installer.Action.UPDATE);
        eq("oasis update script", "VeraDroid-Update.sh", p.script);
        eq("oasis update zip", "https://veradroid.wenjin.jp/static/VeraDroid-Legacy.zip", p.zipUrl);
        p = Installer.plan(model("Paperwhite 6"), Installer.Edition.FULL, Installer.Action.UPDATE);
        eq("pw6 update script", "VeraDroid-Update.sh", p.script);
        for (Installer.Model m : Installer.MODELS) {
            for (Installer.Action ac : Installer.Action.values()) {
                p = Installer.plan(m, Installer.Edition.MINI, ac);
                eq("mini zip " + m.name, "https://veradroid.wenjin.jp/static/VeraDroid-Mini.zip", p.zipUrl);
                eq("mini script " + m.name, "VeraDroid-Mini-Install.sh", p.script);
                eq("mini version " + m.name, "https://veradroid.wenjin.jp/static/mini-latest.json", p.versionUrl);
            }
        }
        eq("suggest usb -> legacy", Installer.TIER_LEGACY, Installer.MODELS.get(Installer.suggest(false, "")).tier);
        eq("suggest mtp -> pw6", Installer.TIER_PW6, Installer.MODELS.get(Installer.suggest(true, "Kindle")).tier);
        eq("suggest scribe", Installer.TIER_K49, Installer.MODELS.get(Installer.suggest(true, "Kindle Scribe")).tier);
        eq("version parse", "2.0.102", Installer.versionOf("{\"version\": \"2.0.102\", \"url\": \"x\"}", "version"));
        eq("version parse bad", "", Installer.versionOf("<html>", "version"));

        // zip 取文件 + 书库显示名
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        z.putNextEntry(new ZipEntry("VeraDroid-Update.sh"));
        z.write("#!/bin/sh\n# Name: VeraDroid 更新\necho u\n".getBytes("UTF-8"));
        z.putNextEntry(new ZipEntry("dir/VeraDroid.sh"));
        z.write("#!/bin/sh\n# Name: VeraDroid 安装（在线）\n# Author: x\necho i\n".getBytes("UTF-8"));
        z.close();
        byte[] zip = bo.toByteArray();
        byte[] sh = Installer.extract(new ByteArrayInputStream(zip), "VeraDroid.sh");
        yes("extract found", sh != null);
        eq("shelf name", "VeraDroid 安装（在线）", Installer.shelfName(sh, "VeraDroid.sh"));
        yes("looks like script", Installer.looksLikeScript(sh));
        yes("html is not script", !Installer.looksLikeScript("<html><body>404</body></html>".getBytes("UTF-8")));
        eq("extract missing", null, Installer.extract(new ByteArrayInputStream(zip), "VeraDroid-Legacy.sh"));
        eq("shelf name fallback", "VeraDroid-Legacy", Installer.shelfName("echo".getBytes("UTF-8"), "VeraDroid-Legacy.sh"));

        // 真实安装包（构建脚本会先下载到 tests/fixtures/ 下；没有就跳过）
        File fx = new File("tests/fixtures");
        String[][] real = { { "VeraDroid.zip", "VeraDroid.sh", "VeraDroid-Update.sh" }, { "VeraDroid-Experimental.zip", "VeraDroid-Experimental.sh", "VeraDroid-Update.sh" },
            { "VeraDroid-Legacy.zip", "VeraDroid-Legacy.sh", "VeraDroid-Update.sh" }, { "VeraDroid-Mini.zip", "VeraDroid-Mini-Install.sh", null } };
        for (String[] r : real) {
            File zf = new File(fx, r[0]);
            if (!zf.isFile()) { System.out.println("skip real zip " + r[0]); continue; }
            for (int i = 1; i < r.length; i++) {
                if (r[i] == null) continue;
                byte[] b = Installer.extract(new java.io.FileInputStream(zf), r[i]);
                yes("real " + r[0] + " has " + r[i], b != null && Installer.looksLikeScript(b));
                if (b != null) System.out.println("  " + r[0] + " / " + r[i] + " -> 书库显示「" + Installer.shelfName(b, r[i]) + "」");
            }
        }
    }

    static void usb() {
        eq("usb mtp", UsbKind.MTP, UsbKind.classify(0x1949, new int[] { 6 }, null));
        eq("usb mtp by name", UsbKind.MTP, UsbKind.classify(0x1949, new int[] { 255 }, new String[] { "MTP" }));
        eq("usb vendor-specific", UsbKind.MTP, UsbKind.classify(0x1949, new int[] { 255 }, new String[] { null }));
        eq("usb mass", UsbKind.MASS, UsbKind.classify(0x1949, new int[] { 8 }, null));
        eq("usb other vendor", UsbKind.NONE, UsbKind.classify(0x18d1, new int[] { 6 }, null));
        eq("usb hid", UsbKind.NONE, UsbKind.classify(0x1949, new int[] { 3 }, null));
        yes("looks kindle", UsbKind.looksKindle("Kindle Paperwhite", null));
    }

    static void bookText() throws Exception {
        // TXT：GB18030 编码、章节识别
        File t = File.createTempFile("booktext", ".txt");
        FileOutputStream fo = new FileOutputStream(t);
        fo.write("第一章 开始\r\n  这是正文。\r\n\r\n第二章 继续\r\n更多正文。\r\n".getBytes("GB18030"));
        fo.close();
        BookText b = BookText.load(t);
        eq("txt gbk text", "第一章 开始\n这是正文。\n第二章 继续\n更多正文。", b.text);
        eq("txt chapters", 2, b.chapters.size());
        eq("txt chapter2", "第二章 继续", b.chapterAt(b.text.indexOf("更多")));
        t.delete();
        eq("decode utf8 bom", "中", BookText.decode(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, (byte) 0xE4, (byte) 0xB8, (byte) 0xAD }));

        // EPUB：container → OPF → spine 顺序，去标签、实体
        File e = File.createTempFile("booktext", ".epub");
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(e));
        put(z, "mimetype", "application/epub+zip");
        put(z, "META-INF/container.xml", "<?xml version=\"1.0\"?><container><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>");
        put(z, "OEBPS/content.opf", "<package><metadata><dc:title>测试书</dc:title></metadata><manifest>"
            + "<item id=\"c2\" href=\"Text/ch%202.xhtml\" media-type=\"application/xhtml+xml\"/>"
            + "<item id=\"c1\" href='Text/ch1.xhtml' media-type=\"application/xhtml+xml\"/>"
            + "<item id=\"css\" href=\"s.css\" media-type=\"text/css\"/></manifest>"
            + "<spine><itemref idref=\"c1\"/><itemref idref=\"c2\"/></spine></package>");
        put(z, "OEBPS/Text/ch1.xhtml", "<html><head><title>x</title><style>p{}</style></head><body><h1>第一章</h1><p>甲&amp;乙&#x4E2D;&nbsp;丙</p><p>第二<b>段</b></p></body></html>");
        put(z, "OEBPS/Text/ch 2.xhtml", "<html><body><h2>第二章</h2><p>尾<ruby>字<rt>zi</rt></ruby>声</p><br/>结束</body></html>");
        z.close();
        b = BookText.load(e);
        eq("epub title", "测试书", b.title);
        eq("epub text", "第一章\n甲&乙中 丙\n第二段\n第二章\n尾字声\n结束", b.text);
        eq("epub chapters", 2, b.chapters.size());
        eq("epub chapter title", "第二章", b.chapters.get(1).title);
        eq("epub chapterAt", "第一章", b.chapterAt(3));
        e.delete();
    }

    static void put(ZipOutputStream z, String n, String s) throws Exception {
        z.putNextEntry(new ZipEntry(n));
        z.write(s.getBytes("UTF-8"));
        z.closeEntry();
    }

    static List<String> optsOf(String model, String fw) { return Jailbreak.recommend(model, fw).options; }
    static List<String> L(String... s) { return java.util.Arrays.asList(s); }

    static void jailbreak() {
        // 固件号
        eq("fw version.txt", "5.16.2.1.1", Jailbreak.parseFirmware("Kindle 5.16.2.1.1 (4182990002)\n"));
        eq("fw plain", "5.18.1", Jailbreak.parseFirmware("5.18.1"));
        eq("fw cn", "5.20.2.0.1", Jailbreak.parseFirmware("固件版本：Kindle 5.20.2.0.1（123）"));
        eq("fw fullwidth", "5.19.6", Jailbreak.parseFirmware("５．１９．６"));
        eq("fw year", "", Jailbreak.parseFirmware("2026.12"));
        eq("fw junk", "", Jailbreak.parseFirmware("abc"));
        eq("fw null", "", Jailbreak.parseFirmware(null));
        // 区间
        yes("range prefix hi", Jailbreak.inRange("5.19.5.0.1", "5.16.3", "5.19.5"));
        yes("range above", !Jailbreak.inRange("5.19.6", "5.16.3", "5.19.5"));
        yes("range lo", !Jailbreak.inRange("5.16.2.1.1", "5.16.3", "5.19.5"));
        yes("range prefix top", Jailbreak.inRange("5.20.2.0.1", "5.17.1", "5.20.2.0.1"));
        yes("range vera over", !Jailbreak.inRange("5.20.2.0.2", "5.17.1", "5.20.2.0.1"));
        eq("cmp", 1, Jailbreak.cmpVer("5.19.10", "5.19.9"));
        // 方法表（参数是 models.js 的机型 id）
        eq("pw6 5.18.1", L("spidercat", "vera", "sanctuary"), optsOf("pw6", "5.18.1"));
        eq("pw5 5.16.3", L("spidercat", "winterbreak"), optsOf("pw5", "5.16.3"));
        eq("kt6 5.19.4 (vera 表里没有 5.19.4，在范围内 → 用旧的)", L("spidercat", "vera", "shadow"), optsOf("kt6", "5.19.4"));
        eq("kt5 5.19.4 (KT5 的 Véra 只到 5.19.2.0.1)", L("spidercat", "shadow"), optsOf("kt5", "5.19.4"));
        eq("ks2 5.19.5.0.1", L("spidercat", "vera", "shadow"), optsOf("ks2", "5.19.5.0.1"));
        eq("cs 5.19.6", L("vera", "shadow"), optsOf("cs", "5.19.6"));
        eq("kt6 5.20.2.0.1 primary", "vera", Jailbreak.recommend("kt6", "5.20.2.0.1").primary);
        eq("kt6 5.20.2.0.1 auto", "auto", Jailbreak.recommend("kt6", "5.20.2.0.1").kind);
        eq("ks 5.20.1", "vera", Jailbreak.recommend("ks", "5.20.1").primary);
        eq("pw6 5.20.3 vera", "vera", Jailbreak.recommend("pw6", "5.20.3").primary);
        eq("cs 5.20.3 vera", "vera", Jailbreak.recommend("cs", "5.20.3").primary);
        eq("kt6 5.20.3 vera", "vera", Jailbreak.recommend("kt6", "5.20.3").primary);
        eq("kt5 5.20.1 none (表里 KT5 只到 5.19.2.0.1)", "none", Jailbreak.recommend("kt5", "5.20.1").kind);
        eq("too new", "none", Jailbreak.recommend("pw6", "5.20.4").kind);
        yes("too new reason uses table max", Jailbreak.recommend("pw6", "5.20.4").reason.contains("5.20.3"));
        eq("vera max", "5.20.3", Jailbreak.veraMax());
        eq("pw4 spidercat", "spidercat", Jailbreak.recommend("pw4", "5.17.0").primary);
        yes("pw4 limited", Jailbreak.recommend("pw4", "5.17.0").limited);
        yes("oa3 no vera", !optsOf("oa3", "5.18.1").contains("vera"));
        eq("kt4 5.19.6", "none", Jailbreak.recommend("kt4", "5.19.6").kind);
        eq("old guide", "guide", Jailbreak.recommend("pw3", "5.16.2.1.1").kind);
        eq("old winterbreak", "winterbreak", Jailbreak.recommend("pw3", "5.16.2.1.1").primary);
        eq("very old", "legacy", Jailbreak.recommend("pw2", "5.4.3").primary);
        eq("ks3", "none", Jailbreak.recommend("ks3", "5.18.1").kind);
        eq("ksc", "none", Jailbreak.recommend("ksc", "").kind);
        eq("new model", "none", Jailbreak.recommend("pw7", "5.19.0").kind);
        eq("need fw", "needFw", Jailbreak.recommend("pw6", "").kind);
        eq("need model", "needModel", Jailbreak.recommend("", "5.18.1").kind);
        eq("raw text", "vera", Jailbreak.recommend("pw6", "Kindle 5.19.6 (123)").primary);
        eq("book spidercat", "spidercat.azw3", Jailbreak.method("spidercat").bookName());
        eq("book vera", "https://kindlemodding.org/vera/books/fontcal.azw3", Jailbreak.method("vera").bookUrl());
        eq("book shadow", null, Jailbreak.method("shadow").bookName());
        eq("vera full auto", Jailbreak.AUTO_FULL, Jailbreak.method("vera").auto);
        // 只有一种能自动准备的方法 → 跳过选方法页
        eq("auto options cs 5.19.6", L("vera"), Jailbreak.autoOptions(Jailbreak.recommend("cs", "5.19.6")));
        eq("auto options pw6 5.18.1", L("spidercat", "vera"), Jailbreak.autoOptions(Jailbreak.recommend("pw6", "5.18.1")));
        eq("auto options pw3", 0, Jailbreak.autoOptions(Jailbreak.recommend("pw3", "5.16.2.1.1")).size());
        // Véra 书
        Jailbreak.VeraBook vb = Jailbreak.veraBook("pw6", "Kindle 5.20.2.0.1 (123)");
        eq("vera url", "https://kindlemodding.org/vera/books/pw6-5.20.2.0.1-jb.azw3", vb.url);
        eq("vera name", "pw6-5.20.2.0.1-jb.azw3", vb.name);
        yes("vera exact", vb.exact);
        Jailbreak.VeraBook near = Jailbreak.veraBook("pw6", "5.19.3.5");
        eq("vera nearest older", "5.19.3.0.1", near.fw);
        yes("vera not exact", !near.exact);
        eq("vera kt6 code", "kt6-5.18.1.5-jb.azw3", Jailbreak.veraBook("kt6", "5.18.1.5").name);
        eq("vera below table", null, Jailbreak.veraBook("pw6", "5.16.0"));
        eq("vera above table", null, Jailbreak.veraBook("pw6", "5.21"));
        eq("vera unknown model", null, Jailbreak.veraBook("pw4", "5.18.1"));
        eq("vera rec book", "cs-5.19.6-jb.azw3", Jailbreak.recommend("cs", "5.19.6").vera.name);
        List<String[]> bk = Jailbreak.books("vera", vb);
        eq("books vera n", 2, bk.size());
        eq("books vera 1", "fontcal.azw3", bk.get(0)[0]);
        eq("books vera 2 url", vb.url, bk.get(1)[1]);
        eq("books spidercat", "https://kindlemodding.org/spidercat/spidercat.azw3", Jailbreak.books("spidercat", null).get(0)[1]);
        eq("books shadow", 0, Jailbreak.books("shadow", null).size());
        // 网页刷新表
        String page = "<script>\nconst resolutions = {\n  KT6: {\n    firmwares: [\n      '5.21.1',\n      '5.20.3',\n    ],\n  },\n  // PW6: {\n  //  '5.99',\n  PW6: {\n    firmwares: [\n      '5.21.0',\n    ],\n  },\n  NEWX: {\n    firmwares: [\n      '5.30.1'\n    ],\n  },\n};\nconst result = 1;\n</script>";
        Map<String, Jailbreak.VeraFw> t = Jailbreak.parseVeraPage(page);
        eq("page models", 3, t.size());
        eq("page kt6", L("5.21.1", "5.20.3"), t.get("kt6").fws);
        eq("page pw6", L("5.21.0"), t.get("pw6").fws);
        eq("page unknown code kept", "newx", t.get("newx").code);
        eq("page none", null, Jailbreak.parseVeraPage("<html>nothing</html>"));
        Map<String, Jailbreak.VeraFw> saved = new java.util.LinkedHashMap<String, Jailbreak.VeraFw>(Jailbreak.veraTable());
        Jailbreak.setVeraTable(t);
        eq("set table", "kt6-5.21.1-jb.azw3", Jailbreak.veraBook("kt6", "5.21.1").name);
        Jailbreak.setVeraTable(null);
        eq("set table null keeps", "5.30.1", Jailbreak.veraMax());
        Jailbreak.setVeraTable(saved);
        eq("table restored", "5.20.3", Jailbreak.veraMax());
        // 越狱用的书（收尾时删）
        yes("jb book spidercat", Jailbreak.isJbBook("SpiderCat.azw3"));
        yes("jb book vera", Jailbreak.isJbBook("pw6-5.20.2.0.1-jb.azw3"));
        yes("not jb book", !Jailbreak.isJbBook("Vera Wang.azw3"));
        yes("not jb book 2", !Jailbreak.isJbBook("三体.azw3"));
        List<Jailbreak.Entry> dd = new ArrayList<Jailbreak.Entry>();
        dd.add(new Jailbreak.Entry("fontcal.azw3", 1, false));
        dd.add(new Jailbreak.Entry("fontcal.sdr", 0, true));
        dd.add(new Jailbreak.Entry("cs-5.19.6-jb.azw3", 1, false));
        dd.add(new Jailbreak.Entry("cs-5.19.6-jb.sdr", 0, true));
        dd.add(new Jailbreak.Entry("三体.azw3", 1, false));
        dd.add(new Jailbreak.Entry("三体.sdr", 0, true));
        dd.add(new Jailbreak.Entry("spidercat.azw3", 0, true));
        eq("jb cleanup", 4, Jailbreak.jbBookCleanup(dd).size());
        // 机型
        eq("jbKey kt6", "k11", Jailbreak.jbKey("kt6"));
        eq("jbKey unknown old", "old", Jailbreak.jbKey("kv"));
        eq("indexOf ks2", "ks2", Jailbreak.MODELS.get(Jailbreak.indexOf("ks2")).id);
        eq("indexOf oa3 → pw4 group", "kpw4", Jailbreak.MODELS.get(Jailbreak.indexOf("oa3")).key);
        eq("indexOf kt7 → new", "new", Jailbreak.MODELS.get(Jailbreak.indexOf("kt7")).key);
        eq("serial pw6", "pw6", Health.fromSerial("G00 33W 0123 4567"));
        eq("serial old format", "pw2", Health.fromSerial("B0D4 1234 5678"));
        eq("serial unknown", null, Health.fromSerial("XYZ"));
        eq("suggest usb", "kpw4", Jailbreak.MODELS.get(Jailbreak.suggest(false, "")).key);
        eq("suggest cs", "cs7", Jailbreak.MODELS.get(Jailbreak.suggest(true, "Kindle Colorsoft")).key);
        eq("suggest scribe", "scribe", Jailbreak.MODELS.get(Jailbreak.suggest(true, "Kindle Scribe")).key);
        // 占位文件
        long MB = Jailbreak.MB;
        eq("fill unknown", "unknown", Jailbreak.fillerPlan(-1).action);
        eq("fill low", "low", Jailbreak.fillerPlan(49 * MB).action);
        eq("fill skip 50", "skip", Jailbreak.fillerPlan(50 * MB).action);
        eq("fill skip 90", "skip", Jailbreak.fillerPlan(90 * MB).action);
        Jailbreak.FillPlan fp = Jailbreak.fillerPlan(90 * MB + 1);
        eq("fill 90+1 bytes", 20 * MB, fp.bytes);
        fp = Jailbreak.fillerPlan(3000 * MB + 123456);
        eq("fill 3000 bytes", 2930 * MB, fp.bytes);
        eq("fill 3000 parts", L("1073741824", "1073741824", String.valueOf(882 * MB)), strs(fp.parts));
        yes("fill after ~70", fp.after >= 70 * MB && fp.after < 71 * MB);
        for (long f : new long[] { 91, 100, 500, 4096, 30000 }) {
            Jailbreak.FillPlan q = Jailbreak.fillerPlan(f * MB + 777);
            long sum = 0; for (long x : q.parts) sum += x;
            yes("fill range " + f, q.after >= 50 * MB && q.after <= 90 * MB && sum == q.bytes);
        }
        eq("filler 1", "VeraDroid-越狱占位.dat", Jailbreak.fillerName(1));
        eq("filler 3", "VeraDroid-越狱占位-3.dat", Jailbreak.fillerName(3));
        yes("filler match", Jailbreak.isFiller("VeraDroid-越狱占位-12.dat") && !Jailbreak.isFiller("VeraDroid-越狱占位.bin"));
        eq("filler idx", 12, Jailbreak.fillerIndex("VeraDroid-越狱占位-12.dat"));
        eq("filler next", L("VeraDroid-越狱占位-2.dat", "VeraDroid-越狱占位-3.dat"), Jailbreak.nextFillerNames(L("VeraDroid-越狱占位.dat", "x"), 2));
        // .bin 清理
        List<Jailbreak.Entry> root = new ArrayList<Jailbreak.Entry>();
        root.add(new Jailbreak.Entry("update.bin", 10, false));
        root.add(new Jailbreak.Entry("Update_KT6_5.18.1.bin", 20, false));
        root.add(new Jailbreak.Entry("update.bin.tmp.partial", 0, true));
        root.add(new Jailbreak.Entry("documents", 0, true));
        root.add(new Jailbreak.Entry("bin", 0, true));
        root.add(new Jailbreak.Entry("x.BIN", 1, false));
        root.add(new Jailbreak.Entry("binfolder.bin", 0, true));
        root.add(new Jailbreak.Entry("VeraDroid-越狱占位.dat", 5, false));
        root.add(new Jailbreak.Entry("notes.bin.txt", 1, false));
        List<String> bn = new ArrayList<String>();
        for (Jailbreak.Entry e : Jailbreak.binCleanup(root)) bn.add(e.name);
        eq("bin cleanup", L("update.bin", "Update_KT6_5.18.1.bin", "update.bin.tmp.partial", "x.BIN"), bn);
        // 痕迹 / 重启后判断
        List<Jailbreak.Entry> plainRoot = new ArrayList<Jailbreak.Entry>();
        plainRoot.add(new Jailbreak.Entry("documents", 0, true));
        plainRoot.add(new Jailbreak.Entry("system", 0, true));
        List<Jailbreak.Entry> plainDocs = new ArrayList<Jailbreak.Entry>();
        plainDocs.add(new Jailbreak.Entry("三体.epub", 1, false));
        plainDocs.add(new Jailbreak.Entry("VeraDroid.sh", 1, false));
        yes("plain not jb", !Jailbreak.detect(plainRoot, plainDocs).jailbroken());
        List<Jailbreak.Entry> jr = new ArrayList<Jailbreak.Entry>(plainRoot);
        jr.add(new Jailbreak.Entry("extensions", 0, true));
        List<Jailbreak.Entry> jd = new ArrayList<Jailbreak.Entry>();
        jd.add(new Jailbreak.Entry("Run Hotfix.sh", 1, false));
        eq("jb signs", 2, Jailbreak.detect(jr, jd).signs.size());
        List<Jailbreak.Entry> vr = new ArrayList<Jailbreak.Entry>();
        vr.add(new Jailbreak.Entry("veradroid", 0, true));
        yes("veradroid present", Jailbreak.detect(vr, null).veradroid);
        List<String> br = L("documents", "system"), bd = L("spidercat.azw3");
        List<Jailbreak.Entry> a1 = new ArrayList<Jailbreak.Entry>(plainRoot);
        a1.add(new Jailbreak.Entry("mkk", 0, true));
        eq("after yes", "yes", Jailbreak.judgeAfter(br, bd, a1, null).verdict);
        List<Jailbreak.Entry> a2 = new ArrayList<Jailbreak.Entry>(plainRoot);
        a2.add(new Jailbreak.Entry("VeraDroid-越狱占位.dat", 9, false));
        a2.add(new Jailbreak.Entry("update.bin", 9, false));
        Jailbreak.After af = Jailbreak.judgeAfter(br, bd, a2, null);
        eq("after unknown", "unknown", af.verdict);
        eq("after bins", 1, af.bins.size());
        eq("after fillers", 1, af.state.fillers.size());
        List<Jailbreak.Entry> a3 = new ArrayList<Jailbreak.Entry>(plainRoot);
        a3.add(new Jailbreak.Entry("weird", 0, true));
        eq("after maybe", "maybe", Jailbreak.judgeAfter(br, bd, a3, null).verdict);
        // 书
        byte[] book = new byte[5000];
        yes("book ok", Jailbreak.looksLikeBook(book));
        byte[] html = new byte[3000];
        java.util.Arrays.fill(html, (byte) ' ');
        html[3] = '<';
        yes("book html", !Jailbreak.looksLikeBook(html));
        yes("book small", !Jailbreak.looksLikeBook(new byte[100]));
    }

    static List<String> strs(List<Long> l) { List<String> r = new ArrayList<String>(); for (Long x : l) r.add(String.valueOf(x)); return r; }

    // ================================================================== 0.3 新功能
    static void kpaths() {
        eq("join", "documents/a.txt", KPaths.join("documents", "a.txt"));
        eq("join root", "a.txt", KPaths.join("", "a.txt"));
        eq("parent", "documents/dict", KPaths.parent("documents/dict/x.ifo"));
        eq("ext", "azw3", KPaths.ext("书.AZW3"));
        yes("font ttc", KPaths.isFont("a.TTC"));
        yes("not font", !KPaths.isFont("a.ttf.txt"));
        yes("book epub", KPaths.isBook("x.epub"));
        yes("sh not book", !KPaths.isBook("VeraDroid.sh"));
        eq("safeName", "a_b_c", KPaths.safeName("a/b:c", "x"));
        eq("safeName dots", "hidden", KPaths.safeName("..hidden.", "x"));
        eq("safeName empty", "x", KPaths.safeName("  ", "x"));
        eq("apk name", "com.tencent.weread.eink.apk", KPaths.safeApkName("com.tencent.weread.eink.apk"));
        eq("apk name spaces", "My_App_v2.apk", KPaths.safeApkName("My App v2.apk"));
        yes("apk name chinese fallback", KPaths.safeApkName("微信读书.apk").startsWith("app-"));
        KFile f = KFile.in("documents/dict", "a.ifo", 10, 0, false);
        eq("kfile name", "a.ifo", f.name);
        eq("kfile path", "documents/dict/a.ifo", f.path);
    }

    static Health.Check find(List<Health.Check> cs, String id) {
        for (Health.Check c : cs) if (c.id.equals(id)) return c;
        return null;
    }

    static void health() {
        eq("model pw6", "pw6", Health.modelId("pw6\n"));
        eq("model paren", "kt5", Health.modelId("Kindle (kt5)"));
        eq("model colorsoft", "cs", Health.modelId("Colorsoft"));
        eq("model ko3", "oa3", Health.modelId("ko3"));
        eq("model unknown", null, Health.modelId("Kindle Paperwhite"));
        eq("family pw5", "k49", Health.family("pw5"));
        eq("family kt7", "pw6", Health.family("kt7"));
        eq("family oa2", "legacy", Health.family("oa2"));
        eq("family null", null, Health.family(null));
        eq("latest pw6", "https://veradroid.wenjin.jp/static/bootstrap-pw6.json", Health.latestUrl("pw6"));
        eq("latest legacy", "https://veradroid.wenjin.jp/static/bootstrap-legacy.json", Health.latestUrl("legacy"));
        eq("latest mini", "build", Health.latestField("mini"));
        eq("latest none", null, Health.latestUrl(null));

        Health.Input in = new Health.Input();
        in.free = 5L * Health.GB;
        in.firmware = "Kindle 5.17.1.0.3 (4418920049)";
        in.model = "pw6";
        in.installed = "2.0.100";
        in.latest = "2.0.105";
        in.root = new ArrayList<KFile>();
        in.root.add(new KFile("documents", 0, 0, true));
        in.root.add(new KFile("update.bin", 300 * Health.MB, 0, false));
        in.root.add(new KFile("update.bin.tmp.partial", 0, 0, true));
        in.root.add(new KFile("VeraDroid-越狱占位.dat", 1024 * Health.MB, 0, false));
        in.root.add(new KFile("VeraDroid-越狱占位-2.dat", 10 * Health.MB, 0, false));
        in.root.add(new KFile("notes.bin", 1, 0, true));
        List<Health.Check> cs = Health.run(in);
        eq("health fw", "5.17.1.0.3", find(cs, "fw").value);
        eq("health model", "Paperwhite 6", find(cs, "model").value);
        yes("health free ok", find(cs, "free").ok);
        yes("health ver old", !find(cs, "ver").ok);
        yes("health ver note", find(cs, "ver").note.contains("2.0.105"));
        Health.Check bin = find(cs, "bin");
        yes("health bin warn", !bin.ok);
        eq("health bin fix", 2, bin.fix.size());
        eq("health bin bytes", 300 * Health.MB, bin.fixBytes);
        Health.Check fl = find(cs, "filler");
        eq("health filler fix", 2, fl.fix.size());
        eq("health filler verdict", "建议处理", fl.verdict());
        in.installed = "2.0.105";
        yes("health ver same ok", find(Health.run(in), "ver").ok);
        in.installed = "2.0.110";
        yes("health ver newer ok", find(Health.run(in), "ver").ok);
        in.latest = null;
        Health.Check off = find(Health.run(in), "ver");
        yes("health offline ok", off.ok);
        yes("health offline note", off.note.contains("查不到"));
        in.installed = null;
        eq("health not installed", "没装", find(Health.run(in), "ver").value);
        in.vdFolder = true;
        yes("health vd folder no version", find(Health.run(in), "ver").value.contains("读不到版本号"));
        in.vdFolder = false;
        in.mini = true; in.miniVersion = "41"; in.latest = "45";
        Health.Check mv = find(Health.run(in), "ver");
        yes("health mini old", !mv.ok);
        eq("health mini value", "Mini 41", mv.value);
        in.root = null;
        eq("health wifi no root checks", null, find(Health.run(in), "bin"));
        in.free = 200 * Health.MB;
        yes("health free low", !find(Health.run(in), "free").ok);
        in.free = 600 * Health.MB;
        yes("health free <1G with vd", !find(Health.run(in), "free").ok);
        in.mini = false; in.installed = null;
        yes("health free <1G no vd", find(Health.run(in), "free").ok);
        in.free = -1;
        eq("health free unknown", "读不到", find(Health.run(in), "free").value);
        in.firmware = "garbage";
        eq("health fw unknown", "读不到", find(Health.run(in), "fw").value);

        eq("space docs", 0, Health.spaceCat("documents/a.epub"));
        eq("space backup", 3, Health.spaceCat("veradroid/backup/user-backup-20261201-101010.tgz"));
        eq("space program", 1, Health.spaceCat("veradroid/bin/x"));
        eq("space mini", 1, Health.spaceCat("veradroid-mini/x"));
        eq("space data", 2, Health.spaceCat("system/veradroid/data.img"));
        eq("space other", 4, Health.spaceCat("system/version.txt"));
        eq("space other2", 4, Health.spaceCat("fonts/a.ttf"));
        long[] t = { Health.GB, 100 * Health.MB, 0, 2 * Health.GB, 0 };
        yes("space backup big", !Health.spaceCheck(t, false).ok);
        t[3] = 10;
        Health.Check sc = Health.spaceCheck(t, true);
        yes("space ok", sc.ok);
        yes("space partial", sc.value.startsWith("约"));
    }

    static void clippings() throws Exception {
        String en = "﻿The Great Gatsby (F. Scott Fitzgerald)\r\n- Your Highlight on page 12 | Location 170-172 | Added on Monday, January 2, 2023 10:11:12 PM\r\n\r\nSo we beat on, boats against the current.\r\n==========\r\n"
            + "The Great Gatsby (F. Scott Fitzgerald)\r\n- Your Note on page 12 | Location 172 | Added on Monday, January 2, 2023 10:12:00 PM\r\n\r\nFamous last line\r\n==========\r\n"
            + "The Great Gatsby (F. Scott Fitzgerald)\r\n- Your Bookmark on page 20 | Location 300 | Added on Monday, January 2, 2023 10:13:00 PM\r\n\r\n\r\n==========\r\n"
            + "三体 (刘慈欣)\r\n- 您在第 5 页（位置 #70-71）的标注 | 添加于 2024年3月4日星期一 下午8:09:10\r\n\r\n给岁月以文明，而不是给文明以岁月。\r\n==========\r\n"
            + "三体 (刘慈欣)\r\n- 您在位置 #70-72的标注 | 添加于 2024年3月4日星期一 下午8:10:00\r\n\r\n给岁月以文明，而不是给文明以岁月。\r\n==========\r\n"
            + "三体 (刘慈欣)\r\n- 您在位置 #500 的笔记 | 添加于 2024年3月5日星期二 上午9:00:00\r\n\r\n单独的一条笔记\r\n==========\r\n"
            + "读书笔记（Some Author (Jr.)）\r\n- Your Highlight on Location 5-6 | Added on Tuesday\r\n\r\n第一行\n第二行\r\n==========\r\n";
        List<Clippings.Clip> cs = Clippings.parse(en);
        eq("clip count", 7, cs.size());
        Clippings.Clip c0 = cs.get(0);
        eq("clip title", "The Great Gatsby", c0.title);
        eq("clip author", "F. Scott Fitzgerald", c0.author);
        eq("clip page", "12", c0.page);
        eq("clip loc", "170-172", c0.location);
        eq("clip added", "Monday, January 2, 2023 10:11:12 PM", c0.added);
        eq("clip text", "So we beat on, boats against the current.", c0.text);
        eq("clip note kind", "note", cs.get(1).kind);
        eq("clip bookmark", "bookmark", cs.get(2).kind);
        eq("clip zh title", "三体", cs.get(3).title);
        eq("clip zh author", "刘慈欣", cs.get(3).author);
        eq("clip zh page", "5", cs.get(3).page);
        eq("clip zh loc", "70-71", cs.get(3).location);
        eq("clip zh added", "2024年3月4日星期一 下午8:09:10", cs.get(3).added);
        eq("clip zh loc2", "70-72", cs.get(4).location);
        eq("clip zh note", "note", cs.get(5).kind);
        eq("clip nested author", "Some Author (Jr.)", cs.get(6).author);
        eq("clip nested title", "读书笔记", cs.get(6).title);
        eq("clip multiline", "第一行\n第二行", cs.get(6).text);
        List<Clippings.Book> bs = Clippings.books(cs);
        eq("books count", 3, bs.size());
        Clippings.Book g = bs.get(0);
        eq("gatsby clips (bookmark dropped, note attached)", 1, g.clips.size());
        eq("gatsby note attached", "Famous last line", g.clips.get(0).note);
        eq("gatsby counts", 1, g.count("note"));
        Clippings.Book tb = bs.get(1);
        eq("santi dedupe", 2, tb.clips.size());
        eq("santi newer kept", "70-72", tb.clips.get(0).location);
        String md = Clippings.markdown(g, "2026-12-13");
        yes("md title", md.startsWith("# The Great Gatsby\n"));
        yes("md author", md.contains("作者：F. Scott Fitzgerald"));
        yes("md quote", md.contains("> So we beat on"));
        yes("md note", md.contains("**笔记：** Famous last line"));
        yes("md where", md.contains("第 12 页 · 位置 170-172"));
        String md2 = Clippings.markdown(bs.get(2), null);
        yes("md multiline quote", md2.contains("> 第一行\n> 第二行"));
        eq("md file", "三体.md", Clippings.fileName(tb));
        eq("decode bom", "a", Clippings.decode(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a' }));
        eq("parse empty", 0, Clippings.parse("").size());
        eq("parse junk", 0, Clippings.parse("hello\nworld").size());
    }

    static void encoding() throws Exception {
        String zh = "第一章 风起\n\n他推开门，看见院子里的桂花开了。“今天真是个好日子，”他说，“我们出去走走吧。”\n这是一个普通的故事，讲的是一个人在城市里生活和工作的经历。\n";
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 20; i++) big.append(zh);
        String text = big.toString();
        eq("enc utf8", "UTF-8", TextEncoding.detect(text.getBytes("UTF-8"), Integer.MAX_VALUE));
        String gb = TextEncoding.detect(text.getBytes("GBK"), Integer.MAX_VALUE);
        yes("enc gbk " + gb, gb.equals("GBK") || gb.equals("GB18030"));
        String tw = "第一章 風起\n\n他推開門，看見院子裡的桂花開了。「今天真是個好日子，」他說，「我們出去走走吧。」\n這是一個普通的故事，講的是一個人在城市裡生活和工作的經歷。\n";
        StringBuilder tb = new StringBuilder();
        for (int i = 0; i < 20; i++) tb.append(tw);
        eq("enc big5", "Big5", TextEncoding.detect(tb.toString().getBytes("Big5"), Integer.MAX_VALUE));
        eq("enc utf16le bom", "UTF-16LE", TextEncoding.detect(("﻿" + text).getBytes("UTF-16LE"), Integer.MAX_VALUE));
        eq("enc utf16be bom", "UTF-16BE", TextEncoding.detect(("﻿" + text).getBytes("UTF-16BE"), Integer.MAX_VALUE));
        eq("enc utf16le nobom", "UTF-16LE", TextEncoding.detect(("Chapter 1\n" + text).getBytes("UTF-16LE"), Integer.MAX_VALUE));
        eq("enc utf16le pure cjk", "UTF-16LE", TextEncoding.detect(text.replace("\n", "").getBytes("UTF-16LE"), Integer.MAX_VALUE));
        eq("enc ascii", "UTF-8", TextEncoding.detect("hello world".getBytes("US-ASCII"), 100));
        byte[] u8 = text.getBytes("UTF-8");
        eq("enc utf8 truncated mid-char", "UTF-8", TextEncoding.detect(u8, u8.length - 1));
        // 4 字节的 GB18030 字（不在 GBK 里）
        String ext = text + "€𠀀";
        String g18 = TextEncoding.detect(ext.getBytes("GB18030"), Integer.MAX_VALUE);
        eq("enc gb18030", "GB18030", g18);
        byte[] conv = TextEncoding.toUtf8(text.getBytes("GBK"), "GBK", true);
        eq("conv bom", 0xEF, conv[0] & 0xff);
        eq("conv text", text, new String(conv, 3, conv.length - 3, "UTF-8"));
        eq("decode strips bom", "ab", TextEncoding.decode("\uFEFFab".getBytes("UTF-16LE"), "UTF-16LE"));
        eq("label gbk", "GBK（国标码）", TextEncoding.label("GB18030"));
        yes("needs fix", TextEncoding.needsFix("GBK") && !TextEncoding.needsFix("UTF-8"));
        eq("roundtrip big5", tb.toString(), new String(TextEncoding.toUtf8(tb.toString().getBytes("Big5"), "Big5", false), "UTF-8"));
    }

    static void stardict() {
        String ifo = "StarDict's dict ifo file\nversion=2.4.2\nbookname=牛津高阶英汉双解\nwordcount=39429\nidxfilesize=1000\nsametypesequence=m\n";
        StarDict.Ifo i = StarDict.parseIfo(ifo);
        yes("ifo valid", i.valid);
        eq("ifo bookname", "牛津高阶英汉双解", i.bookname);
        eq("ifo words", 39429L, i.wordcount);
        eq("ifo idxsize", 1000L, i.idxfilesize);
        yes("ifo crlf", StarDict.parseIfo(ifo.replace("\n", "\r\n")).valid);
        yes("ifo bad magic", !StarDict.parseIfo("hello\nbookname=x\nwordcount=1").valid);
        yes("ifo no wordcount", !StarDict.parseIfo("StarDict's dict ifo file\nbookname=x\n").valid);
        List<String> paths = L("oxford/oxford.ifo", "oxford/oxford.idx", "oxford/oxford.dict.dz", "oxford/oxford.syn",
            "__MACOSX/oxford/._oxford.ifo", "cedict.ifo", "cedict.idx.gz", "cedict.dict", "broken/b.ifo", "broken/b.dict", "readme.txt");
        List<StarDict.Dict> ds = StarDict.group(paths);
        eq("dict groups", 3, ds.size());
        StarDict.Dict ox = ds.get(0);
        yes("ox complete", ox.complete());
        eq("ox files", 4, ox.files.size());
        eq("ox dict", "oxford/oxford.dict.dz", ox.dict);
        eq("ox syn", "oxford/oxford.syn", ox.syn);
        eq("ox dir", "oxford", ox.dir);
        StarDict.Dict ce = ds.get(1);
        yes("cedict complete gz", ce.complete());
        eq("cedict dir root", "", ce.dir);
        StarDict.Dict br = ds.get(2);
        yes("broken incomplete", !br.complete());
        eq("broken missing", ".idx", br.missing());
        yes("problem missing", StarDict.problem(br, i, -1).contains(".idx"));
        eq("problem none", null, StarDict.problem(ox, i, 1000));
        yes("problem idx size", StarDict.problem(ox, i, 999) != null);
        eq("problem gz skip size", null, StarDict.problem(ce, i, 5));
        yes("problem bad ifo", StarDict.problem(ox, StarDict.parseIfo("x"), 1000) != null);
        eq("folder name", "牛津高阶英汉双解", StarDict.folderName(i, "oxford"));
        eq("folder fallback", "oxford", StarDict.folderName(null, "oxford"));
        eq("folder unsafe", "a_b", StarDict.folderName(StarDict.parseIfo("StarDict's dict ifo file\nbookname=a/b\nwordcount=1"), "x"));
        // 同一本里 .idx 和 .idx.gz 都有时用没压缩的
        List<StarDict.Dict> d2 = StarDict.group(L("x.ifo", "x.idx.gz", "x.idx", "x.dict"));
        eq("prefer plain idx", "x.idx", d2.get(0).idx);
    }

    static void saver() throws Exception {
        eq("res pw6", "1264x1680", SaverMaker.resolution("pw6")[0] + "x" + SaverMaker.resolution("pw6")[1]);
        eq("res pw5", 1648, SaverMaker.resolution("pw5")[1]);
        eq("res kt4", 600, SaverMaker.resolution("kt4")[0]);
        eq("res unknown", null, SaverMaker.resolution("zzz"));
        eq("parse ×", 1072, SaverMaker.parse("1072×1448")[0]);
        // 横图铺满竖屏：裁左右
        int[] c = SaverMaker.cover(4000, 3000, 1264, 1680);
        eq("cover wide x", (4000 - 2257) / 2, c[0]);
        eq("cover wide w", 2257, c[2]);
        eq("cover wide h", 3000, c[3]);
        // 很长的竖图：裁上下
        int[] c2 = SaverMaker.cover(1000, 3000, 1264, 1680);
        eq("cover tall w", 1000, c2[2]);
        eq("cover tall h", 1329, c2[3]);
        eq("cover tall y", (3000 - 1329) / 2, c2[1]);
        int[] same = SaverMaker.cover(1264, 1680, 1264, 1680);
        eq("cover same", "0,0,1264,1680", same[0] + "," + same[1] + "," + same[2] + "," + same[3]);
        int[] f = SaverMaker.fit(4000, 3000, 1264, 1680);
        eq("fit wide", "0,366,1264,948", f[0] + "," + f[1] + "," + f[2] + "," + f[3]);
        int[] f2 = SaverMaker.fit(1000, 3000, 1264, 1680);
        eq("fit tall", "352,0,560,1680", f2[0] + "," + f2[1] + "," + f2[2] + "," + f2[3]);
        eq("sample big", 2, SaverMaker.sampleSize(8000, 6000, 1264, 1680));
        eq("sample huge", 4, SaverMaker.sampleSize(8000, 8000, 1264, 1680));
        eq("sample small", 1, SaverMaker.sampleSize(800, 600, 1264, 1680));
        // 灰度
        byte[] g = SaverMaker.gray(new int[] { 0xFFFFFFFF, 0xFF000000, 0xFFFF0000, 0x00000000, 0xFF808080 }, false, false);
        eq("gray white", 255, g[0] & 0xff);
        eq("gray black", 0, g[1] & 0xff);
        eq("gray red", 76, g[2] & 0xff);
        eq("gray transparent=white", 255, g[3] & 0xff);
        eq("gray mid", 128, g[4] & 0xff);
        byte[] gb = SaverMaker.gray(new int[] { 0xFF808080 }, true, false);
        yes("brighten", (gb[0] & 0xff) > 128);
        int[] dull = new int[1000];
        for (int i = 0; i < dull.length; i++) { int v = 100 + i % 50; dull[i] = 0xFF000000 | (v << 16) | (v << 8) | v; }
        byte[] gc = SaverMaker.gray(dull, false, true);
        int mn = 255, mx = 0;
        for (byte x : gc) { mn = Math.min(mn, x & 0xff); mx = Math.max(mx, x & 0xff); }
        yes("contrast stretched " + mn + "-" + mx, mn < 10 && mx > 245);
        // PNG：用 ImageIO 读回来核对
        int w = 37, h = 23;
        byte[] px = new byte[w * h];
        for (int i = 0; i < px.length; i++) px[i] = (byte) ((i * 7) % 256);
        byte[] png = SaverMaker.png(px, w, h);
        java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
        yes("png decodes", im != null);
        eq("png w", w, im.getWidth());
        eq("png h", h, im.getHeight());
        eq("png gray type", java.awt.image.BufferedImage.TYPE_BYTE_GRAY, im.getType());
        boolean same2 = true;
        for (int y = 0; y < h && same2; y++) for (int x = 0; x < w; x++) if ((im.getRaster().getSample(x, y, 0)) != (px[y * w + x] & 0xff)) { same2 = false; break; }
        yes("png pixels roundtrip", same2);
        boolean threw = false;
        try { SaverMaker.png(new byte[3], 2, 2); } catch (IllegalArgumentException e) { threw = true; }
        yes("png size check", threw);
        eq("out name", "海边.png", SaverMaker.outName("海边.jpg", null));
        eq("out name dup", "海边 (1).png", SaverMaker.outName("海边.jpeg", L("海边.PNG")));
        eq("out name default", "default-1.png", SaverMaker.outName("default.jpg", null));
    }

    static void backup() {
        yes("want book", BackupManifest.wants("books", "documents/三体.epub", false));
        yes("want book sub", BackupManifest.wants("books", "documents/科幻/x.azw3", false));
        yes("no script", !BackupManifest.wants("books", "documents/VeraDroid.sh", false));
        yes("no clippings in books", !BackupManifest.wants("books", "documents/My Clippings.txt", false));
        yes("no dict dir in books", !BackupManifest.wants("books", "documents/dict", true));
        yes("no sdr", !BackupManifest.wants("books", "documents/x.sdr", true));
        yes("no hidden", !BackupManifest.wants("books", "documents/.vdsync", true));
        yes("sub folder ok", BackupManifest.wants("books", "documents/科幻", true));
        yes("clip", BackupManifest.wants("clippings", "documents/My Clippings.txt", false));
        yes("progress", BackupManifest.wants("progress", "documents/.vdsync/progress.json", false));
        yes("progress no tmp", !BackupManifest.wants("progress", "documents/.vdsync/inbox/a.tmp", false));
        yes("vdbackup tgz", BackupManifest.wants("vdbackup", "veradroid/backup/user-backup-20261201-101010.tgz", false));
        yes("vdbackup no other", !BackupManifest.wants("vdbackup", "veradroid/backup/x.log", false));
        yes("saver png", BackupManifest.wants("saver", "veradroid/screensaver/a.png", false));
        yes("saver no cache", !BackupManifest.wants("saver", "veradroid/screensaver/.vd-cache", true));
        yes("fonts", BackupManifest.wants("fonts", "fonts/a.otf", false));
        yes("dict any", BackupManifest.wants("dict", "documents/dict/x/x.dict.dz", false));
        eq("roots fonts", 2, BackupManifest.roots("fonts").length);
        eq("catOf clip", "clippings", BackupManifest.catOf("documents/My Clippings.txt"));
        eq("catOf dict", "dict", BackupManifest.catOf("documents/dict/a/a.ifo"));
        eq("catOf progress", "progress", BackupManifest.catOf("documents/.vdsync/progress.json"));
        eq("catOf book", "books", BackupManifest.catOf("documents/a.epub"));
        eq("catOf font k", "fonts", BackupManifest.catOf("fonts/a.ttf"));
        eq("catOf bad", null, BackupManifest.catOf("system/version.txt"));
        yes("unsafe ..", !BackupManifest.safePath("documents/../system/x"));
        yes("unsafe abs", !BackupManifest.safePath("/documents/a"));
        yes("unsafe backslash", !BackupManifest.safePath("documents\\a"));
        yes("unsafe sh", !BackupManifest.safePath("documents/evil.sh"));
        yes("unsafe dir", !BackupManifest.safePath("documents/"));
        yes("unsafe ctrl", !BackupManifest.safePath("documents/a\nb"));
        yes("unsafe prefix", !BackupManifest.safePath("veradroid/bin/x"));
        yes("safe", BackupManifest.safePath("veradroid/screensaver/a.png"));
        List<BackupManifest.Entry> es = new ArrayList<BackupManifest.Entry>();
        es.add(new BackupManifest.Entry("documents/三体.epub", 1000, "books"));
        es.add(new BackupManifest.Entry("documents/My Clippings.txt", 50, "clippings"));
        es.add(new BackupManifest.Entry("fonts/a.ttf", 70, "fonts"));
        String js = BackupManifest.write(es, L("books", "clippings", "fonts"), "数据线（MTP）· PW6", 1765600000000L);
        BackupManifest.Parsed p = BackupManifest.parse(js);
        eq("manifest files", 3, p.files.size());
        eq("manifest path", "documents/三体.epub", p.files.get(0).path);
        eq("manifest size", 1000L, p.files.get(0).size);
        eq("manifest cat", "clippings", p.files.get(1).cat);
        eq("manifest device", "数据线（MTP）· PW6", p.device);
        eq("manifest created", 1765600000000L, p.created);
        BackupManifest.Parsed bad = BackupManifest.parse("{\"v\":1,\"files\":[{\"path\":\"../etc/passwd\",\"size\":1},{\"path\":\"documents/a.txt\",\"size\":2}]}");
        eq("manifest drops unsafe", 1, bad.files.size());
        boolean threw = false;
        try { BackupManifest.parse("{\"v\":2}"); } catch (IllegalArgumentException e) { threw = true; }
        yes("manifest wrong version", threw);
        long[][] t = BackupManifest.totals(es);
        eq("totals books", 1000L, t[0][1]);
        eq("totals fonts n", 1L, t[5][0]);
        yes("zip name", BackupManifest.zipName(0).matches("Kindle备份-\\d{8}-\\d{6}\\.zip"));
        eq("cat name", "词典", BackupManifest.catName("dict"));
    }

    static void bookTools() {
        eq("norm", "三体", BookTools.normTitle("三体 (1).epub"));
        eq("norm fullwidth", "abc", BookTools.normTitle("ＡＢＣ.mobi"));
        eq("norm punct", "三体死神永生", BookTools.normTitle("三体·死神永生.azw3"));
        List<KFile> bs = new ArrayList<KFile>();
        bs.add(new KFile("documents/三体.epub", 100, 3000, false));
        bs.add(new KFile("documents/三体.azw3", 200, 2000, false));
        bs.add(new KFile("documents/三体 (1).epub", 100, 4000, false));
        bs.add(new KFile("documents/球状闪电.txt", 100, 1000, false));
        bs.add(new KFile("documents/活着.pdf", 50, 5000, false));
        List<List<KFile>> sn = BookTools.sameName(bs);
        eq("same name groups", 1, sn.size());
        eq("same name size", 3, sn.get(0).size());
        List<List<KFile>> ss = BookTools.sameSize(bs);
        eq("same size groups", 1, ss.size());
        eq("same size n", 3, ss.get(0).size());
        Map<String, String> h = new java.util.HashMap<String, String>();
        h.put("documents/三体.epub", "aa");
        h.put("documents/三体 (1).epub", "aa");
        h.put("documents/球状闪电.txt", "bb");
        List<List<KFile>> sh = BookTools.sameHash(ss.get(0), h);
        eq("same hash groups", 1, sh.size());
        List<KFile> del = BookTools.suggestDelete(sh.get(0));
        eq("suggest delete newer copy", "三体 (1).epub", del.get(0).name);
        List<KFile> l = new ArrayList<KFile>(bs);
        BookTools.sort(l, BookTools.BY_SIZE);
        eq("sort size", "三体.azw3", l.get(0).name);
        BookTools.sort(l, BookTools.BY_TIME);
        eq("sort time", "活着.pdf", l.get(0).name);
        BookTools.sort(l, BookTools.BY_EXT);
        eq("sort ext", "三体.azw3", l.get(0).name);
        eq("sort ext 2", "活着.pdf", l.get(3).name);
        BookTools.Sha1Out o = new BookTools.Sha1Out();
        try { o.write("hello".getBytes("UTF-8")); } catch (Exception e) { }
        eq("sha1", "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d", o.hex());
        eq("sha1 count", 5L, o.count);
    }
}
