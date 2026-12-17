package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.BookText;
import com.veradroid.manager.core.Progress;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;

/** 手机上的书架。 */
public class ShelfActivity extends Activity {
    private static final int REQ_ADD = 21;

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        LinearLayout body = Ui.page(this, "手机上读书", true);
        Ui.primary(body, "从手机文件里添加书", new View.OnClickListener() { @Override public void onClick(View v) { add(); } });
        Ui.para(body, "也可以在“传书”或“阅读进度”里把 Kindle 上的书拉到手机。手机阅读器只支持 TXT 和 EPUB 的文字。").setTextColor(Ui.SUB);
        List<File> bs = Lib.books(this);
        Ui.header(body, "书架（" + bs.size() + "）");
        if (bs.isEmpty()) Ui.para(body, "书架是空的。");
        for (final File f : bs) {
            LinearLayout c = Ui.card(body);
            TextView t = Ui.text(this, f.getName(), 17, Ui.INK);
            c.addView(t);
            String info = Ui.size(f.length());
            String k = null;
            try { k = Lib.key(this, f); } catch (IOException ignored) { }
            if (k != null && Lib.ts(this, k) > 0) {
                info += " · 读到 " + Progress.percentText(Lib.pct(this, k)) + " · " + Ui.time(Lib.ts(this, k));
                if (Lib.ts(this, k) > Lib.synced(this, k)) info += " · 未同步";
            }
            c.addView(Ui.text(this, info, 14, Ui.SUB));
            LinearLayout r = Ui.row(c);
            final String fk = k;
            if (BookText.supported(f.getName()))
                Ui.small(r, "读", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(ShelfActivity.this, ReaderActivity.class).putExtra("path", f.getPath())); } });
            if (fk != null && Lib.ts(this, fk) > 0)
                Ui.small(r, "同步回 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { sync(fk); } });
            Ui.small(r, "删除", new View.OnClickListener() { @Override public void onClick(View v) {
                Ui.confirm(ShelfActivity.this, "从手机删除？", f.getName() + "\n\n只删手机上的这一份，不影响 Kindle。", "删除", new Runnable() {
                    @Override public void run() { f.delete(); render(); }
                });
            } });
        }
    }

    private void sync(final String key) {
        final Store s = Conn.get();
        if (s == null) { Ui.alert(this, "还没连接 Kindle", "请先回首页用数据线或 Wi-Fi 连接 Kindle。"); return; }
        Ui.bg(this, "正在同步回 Kindle…", new Ui.Job<Integer>() {
            @Override Integer run() throws Exception { return Sync.push(ShelfActivity.this, s, Collections.singletonList(key)); }
            @Override void ok(Integer n) { Ui.toast(ShelfActivity.this, "已同步。在 Kindle 上用 VeraDroid 打开这本书就会跳过去"); render(); }
        });
    }

    private void add() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "application/epub+zip", "text/plain", "application/octet-stream" });
        try { startActivityForResult(i, REQ_ADD); } catch (Exception e) { Ui.alert(this, "打不开文件选择", "这台手机没有系统的文件选择器。"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ADD || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        Ui.bg(this, "正在添加…", new Ui.Job<File>() {
            @Override File run() throws Exception {
                String name = Lib.nameSize(ShelfActivity.this, u)[0];
                if (!BookText.supported(name)) throw new IOException("手机阅读器只支持 TXT 和 EPUB。其它格式请用“传书”放进 Kindle 里读。");
                File dst = Lib.target(ShelfActivity.this, name);
                InputStream in = getContentResolver().openInputStream(u);
                if (in == null) throw new IOException("读不了这个文件");
                MtpStore.copy(in, new FileOutputStream(dst), -1, null);
                return dst;
            }
            @Override void ok(File f) { startActivity(new Intent(ShelfActivity.this, ReaderActivity.class).putExtra("path", f.getPath())); }
        });
    }
}
