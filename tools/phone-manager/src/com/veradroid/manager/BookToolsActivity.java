package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

import com.veradroid.manager.core.BookTools;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;
import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.TextEncoding;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 书籍工具：书库整理（按大小 / 格式 / 时间排序、批量删）、重复书查找、TXT 乱码修复。 */
public class BookToolsActivity extends Activity {
    private static final int REQ_TXT = 71;
    private static final long MAX_TXT = 64L * 1024 * 1024;
    private String tab = "lib";
    private List<KFile> books;
    private final Map<String, Store.Item> items = new HashMap<String, Store.Item>();
    private String sortBy = BookTools.BY_TIME;
    private final Set<String> checked = new HashSet<String>();
    // 重复书
    private List<List<KFile>> sameContent, sameName;
    // TXT
    private Map<String, String> txtEnc;
    private boolean keepOrig = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在读取 Kindle 上的书…", new Ui.Job<List<KFile>>() {
            @Override List<KFile> run() throws Exception {
                List<KFile> r = new ArrayList<KFile>();
                items.clear();
                for (Store.Item it : s.list()) {
                    String key = ("books".equals(it.where) ? "books/" : "") + it.name;
                    items.put(key, it);
                    r.add(new KFile(key, it.size, it.time, false));
                }
                return r;
            }
            @Override void ok(List<KFile> r) { books = r; checked.retainAll(items.keySet()); render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "书籍工具", true);
        Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。"); return; }
        LinearLayout tabs = Ui.row(body);
        tabBtn(tabs, "书库整理", "lib");
        tabBtn(tabs, "重复书", "dup");
        tabBtn(tabs, "TXT 乱码", "txt");
        if (books == null) return;
        if ("lib".equals(tab)) renderLib(body);
        else if ("dup".equals(tab)) renderDup(body);
        else renderTxt(body, s);
    }

    private void tabBtn(LinearLayout row, String title, final String id) {
        Button b = Ui.small(row, title, new View.OnClickListener() { @Override public void onClick(View v) { tab = id; checked.clear(); render(); } });
        if (id.equals(tab)) { b.setTextColor(0xFFFFFFFF); b.setBackground(Ui.round(Ui.ACCENT, Ui.dp(this, 8), 0)); }
    }

    private String sub(KFile f) {
        Store.Item it = items.get(f.path);
        return Ui.size(f.size) + (f.time > 0 ? " · " + Ui.time(f.time) : "") + (it != null && "books".equals(it.where) ? " · 安卓 Books" : "");
    }

    private void bookRow(LinearLayout body, final KFile f, String extra) {
        CheckBox cb = Ui.checkRow(body, f.name, sub(f) + (extra == null ? "" : " · " + extra), checked.contains(f.path));
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { if (on) checked.add(f.path); else checked.remove(f.path); }
        });
    }

    private void deleteButton(LinearLayout body) {
        Ui.primary(body, "删除勾选的", new View.OnClickListener() { @Override public void onClick(View v) { deleteChecked(); } });
    }

    // ------------------------------------------------------------------ 书库整理
    private void renderLib(LinearLayout body) {
        long total = 0;
        for (KFile f : books) total += f.size;
        Ui.para(body, "共 " + books.size() + " 个文件，" + Ui.size(total) + "。勾选后可以一起删。").setTextColor(Ui.SUB);
        LinearLayout r = Ui.row(body);
        sortBtn(r, "按时间", BookTools.BY_TIME);
        sortBtn(r, "按大小", BookTools.BY_SIZE);
        sortBtn(r, "按格式", BookTools.BY_EXT);
        sortBtn(r, "按名字", BookTools.BY_NAME);
        List<KFile> l = new ArrayList<KFile>(books);
        BookTools.sort(l, sortBy);
        String lastExt = null;
        for (KFile f : l) {
            if (BookTools.BY_EXT.equals(sortBy)) {
                String e = KPaths.ext(f.name);
                if (!e.equals(lastExt)) { Ui.header(body, e.isEmpty() ? "没有扩展名" : e.toUpperCase()); lastExt = e; }
            }
            bookRow(body, f, null);
        }
        deleteButton(body);
    }

    private void sortBtn(LinearLayout row, String t, final String by) {
        Button b = Ui.small(row, t, new View.OnClickListener() { @Override public void onClick(View v) { sortBy = by; render(); } });
        if (by.equals(sortBy)) b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    }

    private void deleteChecked() {
        final List<Store.Item> del = new ArrayList<Store.Item>();
        List<String> lines = new ArrayList<String>();
        for (String k : checked) { Store.Item it = items.get(k); if (it != null) { del.add(it); lines.add(it.name + "（" + Ui.size(it.size) + "）"); } }
        if (del.isEmpty()) { Ui.toast(this, "还没勾选"); return; }
        Ui.confirmFiles(this, "删除 " + del.size() + " 本书？", "从 Kindle 上删掉，不能恢复：", lines, "删除", new Runnable() {
            @Override public void run() {
                final Store s = Conn.get();
                Ui.ptask(BookToolsActivity.this, "正在删除…", new Ui.PJob() {
                    @Override String run(Ui.Prog p) throws Exception {
                        int i = 0;
                        for (Store.Item it : del) { p.msg("正在删除：" + it.name); s.delete(it); p.update(++i, del.size()); }
                        return "已删除 " + del.size() + " 个。";
                    }
                }, new Runnable() { @Override public void run() { checked.clear(); sameContent = null; sameName = null; load(); } });
            }
        });
    }

    // ------------------------------------------------------------------ 重复书
    private void renderDup(LinearLayout body) {
        Ui.para(body, "找两种重复：内容完全一样的（大小一样再逐个算校验值，要把同样大小的书读一遍）；同一本书的不同格式（书名一样）。").setTextColor(Ui.SUB);
        if (sameContent == null) {
            Ui.primary(body, "开始查找", new View.OnClickListener() { @Override public void onClick(View v) { findDup(); } });
            return;
        }
        Ui.header(body, "内容完全一样（" + sameContent.size() + " 组）");
        if (sameContent.isEmpty()) Ui.para(body, "没有。").setTextColor(Ui.SUB);
        for (List<KFile> g : sameContent) {
            LinearLayout k = Ui.card(body);
            k.addView(Ui.text(this, "一样的 " + g.size() + " 本，默认勾了较新的副本", 14, Ui.SUB));
            for (KFile f : g) bookRow(body, f, null);
        }
        Ui.header(body, "同名不同格式（" + sameName.size() + " 组）");
        if (sameName.isEmpty()) Ui.para(body, "没有。").setTextColor(Ui.SUB);
        for (List<KFile> g : sameName) {
            LinearLayout k = Ui.card(body);
            k.addView(Ui.text(this, "可能是同一本书，自己看着删", 14, Ui.SUB));
            for (KFile f : g) bookRow(body, f, KPaths.ext(f.name).toUpperCase());
        }
        if (!sameContent.isEmpty() || !sameName.isEmpty()) deleteButton(body);
        LinearLayout r = Ui.row(body);
        Ui.small(r, "重新查找", new View.OnClickListener() { @Override public void onClick(View v) { findDup(); } });
    }

    private void findDup() {
        final Store s = Conn.get();
        if (s == null) return;
        final List<KFile> all = new ArrayList<KFile>(books);
        Ui.ptask(this, "正在查找重复的书…", new Ui.PJob() {
            @Override String run(Ui.Prog p) throws Exception {
                Map<String, String> hash = new HashMap<String, String>();
                List<List<KFile>> content = new ArrayList<List<KFile>>();
                for (List<KFile> g : BookTools.sameSize(all)) {
                    for (KFile f : g) {
                        Store.Item it = items.get(f.path);
                        p.msg("正在比对：" + f.name);
                        BookTools.Sha1Out o = new BookTools.Sha1Out();
                        boolean books = "books".equals(it.where);
                        s.fetch(books ? "sdcard" : "kindle", books ? "Books/" + it.name : it.name, o, p);
                        hash.put(f.path, o.hex());
                    }
                    content.addAll(BookTools.sameHash(g, hash));
                }
                final List<List<KFile>> names = BookTools.sameName(all);
                final List<List<KFile>> fc = content;
                Ui.MAIN.post(new Runnable() { @Override public void run() {
                    sameContent = fc;
                    sameName = names;
                    checked.clear();
                    for (List<KFile> g : fc) for (KFile f : BookTools.suggestDelete(g)) checked.add(f.path);
                    render();
                } });
                return null;
            }
        }, null);
    }

    // ------------------------------------------------------------------ TXT 乱码
    private void renderTxt(LinearLayout body, Store s) {
        Ui.para(body, "TXT 在 Kindle 上显示成乱码，多半是 GBK / Big5 / UTF-16 编码。这里识别出来转成 UTF-8。").setTextColor(Ui.SUB);
        Ui.primary(body, "从手机选 TXT，转好再放进 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { Downloads.pick(BookToolsActivity.this, REQ_TXT, "text/plain", true); } });
        Ui.header(body, "Kindle 书库里的 TXT");
        List<KFile> txts = new ArrayList<KFile>();
        for (KFile f : books) if (KPaths.ext(f.name).equals("txt") && !f.path.startsWith("books/")) txts.add(f);
        if (txts.isEmpty()) { Ui.para(body, "书库里没有 TXT。").setTextColor(Ui.SUB); return; }
        if (txtEnc == null) {
            Ui.para(body, txts.size() + " 个 TXT。").setTextColor(Ui.SUB);
            Ui.primary(body, "检查编码", new View.OnClickListener() { @Override public void onClick(View v) { checkTxt(); } });
            return;
        }
        int bad = 0;
        for (KFile f : txts) {
            String cs = txtEnc.get(f.path);
            if (cs == null) continue;
            if (TextEncoding.needsFix(cs)) { bad++; bookRow(body, f, TextEncoding.label(cs) + "，要转"); }
            else {
                LinearLayout k = Ui.card(body);
                k.addView(Ui.text(this, f.name, 16, Ui.INK));
                k.addView(Ui.text(this, "UTF-8，不用转", 13, Ui.OK));
            }
        }
        if (bad == 0) { Ui.para(body, "都是 UTF-8，不用修。"); return; }
        if (s.cable()) {
            CheckBox ko = Ui.check(body, "先把原文件另存一份（xx.txt.orig），再覆盖", keepOrig);
            ko.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { @Override public void onCheckedChanged(CompoundButton b, boolean on) { keepOrig = on; } });
        } else Ui.para(body, "Wi-Fi 连接没法覆盖原文件：转好的会另存为“书名（UTF-8）.txt”，原文件不动。").setTextColor(Ui.WARN);
        Ui.primary(body, "修复勾选的", new View.OnClickListener() { @Override public void onClick(View v) { fixTxt(); } });
    }

    private byte[] fetchAll(Store s, Store.Item it, KindleApi.Progress p) throws IOException {
        if (it.size > MAX_TXT) throw new IOException(it.name + " 太大了（" + Ui.size(it.size) + "）");
        ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.max(1024, it.size));
        s.fetch("kindle", it.name, bo, p);
        return bo.toByteArray();
    }

    private void checkTxt() {
        final Store s = Conn.get();
        final List<KFile> txts = new ArrayList<KFile>();
        for (KFile f : books) if (KPaths.ext(f.name).equals("txt") && !f.path.startsWith("books/")) txts.add(f);
        Ui.ptask(this, "正在检查编码…", new Ui.PJob() {
            @Override String run(Ui.Prog p) throws Exception {
                final Map<String, String> enc = new LinkedHashMap<String, String>();
                String errs = "";
                for (KFile f : txts) {
                    p.msg("正在检查：" + f.name);
                    try {
                        byte[] b = fetchAll(s, items.get(f.path), p);
                        enc.put(f.path, TextEncoding.detect(b, b.length));
                    } catch (IOException e) { errs += f.name + "：" + e.getMessage() + "\n"; }
                }
                Ui.MAIN.post(new Runnable() { @Override public void run() {
                    txtEnc = enc;
                    checked.clear();
                    for (Map.Entry<String, String> e : enc.entrySet()) if (TextEncoding.needsFix(e.getValue())) checked.add(e.getKey());
                    render();
                } });
                return errs.isEmpty() ? null : "有的没读成：\n" + errs.trim();
            }
        }, null);
    }

    private static String utf8Name(String name) { return KPaths.base(name) + "（UTF-8）.txt"; }

    private void fixTxt() {
        final Store s = Conn.get();
        final List<Store.Item> todo = new ArrayList<Store.Item>();
        List<String> lines = new ArrayList<String>();
        final boolean cable = s.cable();
        final boolean orig = keepOrig;
        for (String k : checked) {
            Store.Item it = items.get(k);
            String cs = txtEnc == null ? null : txtEnc.get(k);
            if (it == null || cs == null || !TextEncoding.needsFix(cs)) continue;
            todo.add(it);
            if (cable) {
                if (orig) lines.add("documents/" + it.name + ".orig（原文件另存）");
                lines.add("documents/" + it.name + "（" + TextEncoding.label(cs) + " → UTF-8，覆盖）");
            } else lines.add(utf8Name(it.name) + "（新文件）");
        }
        if (todo.isEmpty()) { Ui.toast(this, "还没勾选要修的"); return; }
        Ui.confirmFiles(this, "修复 " + todo.size() + " 个 TXT？", "要往 Kindle 写这些：", lines, "开始修复", new Runnable() {
            @Override public void run() {
                Ui.ptask(BookToolsActivity.this, "正在修复…", new Ui.PJob() {
                    @Override String run(Ui.Prog p) throws Exception {
                        for (Store.Item it : todo) {
                            p.msg("正在修复：" + it.name);
                            byte[] b = fetchAll(s, it, p);
                            String cs = TextEncoding.detect(b, b.length);
                            if (!TextEncoding.needsFix(cs)) continue;
                            byte[] u = TextEncoding.toUtf8(b, cs, true);
                            if (cable) {
                                if (orig) s.put(it.name + ".orig", new ByteArrayInputStream(b), b.length, true, null);
                                s.put(it.name, new ByteArrayInputStream(u), u.length, true, p);
                            } else s.put(utf8Name(it.name), new ByteArrayInputStream(u), u.length, false, p);
                        }
                        return "修好了 " + todo.size() + " 个。" + (cable ? "拔线后 Kindle 会重新整理书库。" : "");
                    }
                }, new Runnable() { @Override public void run() { txtEnc = null; checked.clear(); load(); } });
            }
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_TXT || res != RESULT_OK) return;
        final List<Uri> us = Downloads.uris(data);
        if (us.isEmpty()) return;
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在识别编码…", new Ui.Job<List<Object[]>>() {
            @Override List<Object[]> run() throws Exception {
                List<Object[]> r = new ArrayList<Object[]>();
                for (Uri u : us) {
                    String n = Lib.nameSize(BookToolsActivity.this, u)[0];
                    byte[] b = Downloads.bytes(BookToolsActivity.this, u, MAX_TXT);
                    String cs = TextEncoding.detect(b, b.length);
                    r.add(new Object[] { n, cs, TextEncoding.needsFix(cs) ? TextEncoding.toUtf8(b, cs, true) : b });
                }
                return r;
            }
            @Override void ok(final List<Object[]> r) {
                List<String> lines = new ArrayList<String>();
                for (Object[] o : r) lines.add(o[0] + "：" + (TextEncoding.needsFix((String) o[1]) ? TextEncoding.label((String) o[1]) + " → UTF-8" : "本来就是 UTF-8，原样放"));
                Ui.confirmFiles(BookToolsActivity.this, "放进 Kindle 书库？", "放进 documents（同名的自动改名，不覆盖）：", lines, "放进去", new Runnable() {
                    @Override public void run() {
                        Ui.ptask(BookToolsActivity.this, "正在放进 Kindle…", new Ui.PJob() {
                            @Override String run(Ui.Prog p) throws Exception {
                                for (Object[] o : r) {
                                    byte[] b = (byte[]) o[2];
                                    p.msg("正在放进 Kindle：" + o[0]);
                                    s.put((String) o[0], new ByteArrayInputStream(b), b.length, false, p);
                                }
                                return "已放进 " + r.size() + " 个 TXT。";
                            }
                        }, new Runnable() { @Override public void run() { load(); } });
                    }
                });
            }
        });
    }
}
