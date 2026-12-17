package com.veradroid.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;

import com.veradroid.manager.core.Health;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;
import com.veradroid.manager.core.SaverMaker;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 屏保制作：从相册选图 → 按屏幕分辨率裁切（或完整显示加白边）→ 8 位灰度（可提亮 / 加对比）→ PNG 写进 veradroid/screensaver/；列出 / 删除已有屏保。 */
public class SaverActivity extends Activity {
    private static final int REQ_IMG = 31;
    private List<KFile> savers;
    private final Map<String, Bitmap> thumbs = new HashMap<String, Bitmap>();
    private int[] res;
    private String resWhy = "";
    private boolean fit, brighten, contrast = true;
    private boolean loaded;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        load();
    }

    private void load() {
        final Fs fs = FsUtil.fs();
        if (fs == null || !fs.fullRoot()) return;
        Ui.bg(this, "正在读取屏保…", new Ui.Job<List<KFile>>() {
            @Override List<KFile> run() throws Exception {
                if (res == null) {
                    String id = Health.modelId(FsUtil.readText(fs, KPaths.VD_MODEL));
                    if (id == null) id = Health.modelId(Conn.usbModel);
                    int[] r = SaverMaker.resolution(id);
                    if (r != null) { res = r; resWhy = "按机型 " + Health.modelName(id); }
                }
                List<KFile> ls = fs.ls(KPaths.SAVER);
                List<KFile> r = new ArrayList<KFile>();
                if (ls != null) for (KFile f : ls) if (!f.folder && KPaths.isImage(f.name)) r.add(f);
                return r;
            }
            @Override void ok(List<KFile> r) { savers = r; loaded = true; render(); loadThumbs(fs, r); }
        });
    }

    private void loadThumbs(final Fs fs, final List<KFile> list) {
        new Thread(new Runnable() {
            @Override public void run() {
                for (final KFile f : list) {
                    if (thumbs.containsKey(f.path) || f.size > 40L * 1024 * 1024) continue;
                    try {
                        byte[] b = FsUtil.readBytes(fs, f.path, 40L * 1024 * 1024);
                        if (b == null) continue;
                        final Bitmap bm = decodeSmall(b, 240);
                        if (bm == null) continue;
                        Ui.MAIN.post(new Runnable() { @Override public void run() { thumbs.put(f.path, bm); if (!isFinishing()) render(); } });
                    } catch (Exception ignored) { }
                }
            }
        }, "thumbs").start();
    }

    static Bitmap decodeSmall(byte[] b, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth <= 0) return null;
        int s = 1;
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o2);
    }

    private void render() {
        LinearLayout body = Ui.page(this, "屏保制作", true);
        final Fs fs = FsUtil.need(this, body, null);
        if (fs == null) return;
        if (!fs.fullRoot()) { Ui.para(body, "屏保放在 Kindle 根目录的 veradroid/screensaver 里，你当时只选了 documents 看不到。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层。"); return; }
        Ui.para(body, "选几张照片，自动裁成 Kindle 屏幕大小、转成黑白，放进 VeraDroid 的屏保文件夹（veradroid/screensaver）。在 Kindle 的 VeraDroid 设置 › 屏保 里选用。").setTextColor(Ui.SUB);

        LinearLayout opt = Ui.card(body);
        opt.addView(Ui.text(this, "屏幕分辨率：" + (res == null ? "还没定" : res[0] + "×" + res[1] + (resWhy.isEmpty() ? "" : "（" + resWhy + "）")), 16, Ui.INK));
        LinearLayout rr = Ui.row(opt);
        Ui.small(rr, "改分辨率", new View.OnClickListener() { @Override public void onClick(View v) { chooseRes(null); } });
        RadioGroup g = new RadioGroup(this);
        final RadioButton cover = new RadioButton(this), whole = new RadioButton(this);
        cover.setText("铺满屏幕（多出来的裁掉）");
        whole.setText("完整显示（空的地方留白）");
        cover.setTextSize(16);
        whole.setTextSize(16);
        cover.setId(View.generateViewId());
        whole.setId(View.generateViewId());
        g.addView(cover);
        g.addView(whole);
        (fit ? whole : cover).setChecked(true);
        g.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() { @Override public void onCheckedChanged(RadioGroup gr, int id) { fit = id == whole.getId(); } });
        opt.addView(g);
        CheckBox cb1 = Ui.check(opt, "提亮一点（照片偏暗时用）", brighten);
        cb1.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() { @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { brighten = on; } });
        CheckBox cb2 = Ui.check(opt, "加对比（灰蒙蒙的照片更清楚）", contrast);
        cb2.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() { @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { contrast = on; } });
        Ui.primary(body, "从相册选图", new View.OnClickListener() { @Override public void onClick(View v) {
            if (res == null) chooseRes(new Runnable() { @Override public void run() { Downloads.pick(SaverActivity.this, REQ_IMG, "image/*", true); } });
            else Downloads.pick(SaverActivity.this, REQ_IMG, "image/*", true);
        } });

        Ui.header(body, loaded ? "Kindle 上的屏保（" + savers.size() + "）" : "Kindle 上的屏保");
        if (loaded && savers.isEmpty()) Ui.para(body, "还没有。");
        if (savers != null) for (final KFile f : savers) {
            LinearLayout k = Ui.card(body);
            k.setOrientation(LinearLayout.HORIZONTAL);
            ImageView iv = new ImageView(this);
            Bitmap bm = thumbs.get(f.path);
            if (bm != null) iv.setImageBitmap(bm); else iv.setBackgroundColor(0xFFEEEEEE);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            k.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 96)));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.setPadding(Ui.dp(this, 12), 0, 0, 0);
            tx.addView(Ui.text(this, f.name, 16, Ui.INK));
            tx.addView(Ui.text(this, Ui.size(f.size), 13, Ui.SUB));
            if (f.name.equalsIgnoreCase("default.png")) tx.addView(Ui.text(this, "VeraDroid 自带的默认屏保", 13, Ui.SUB));
            else {
                LinearLayout r = Ui.row(tx);
                Ui.small(r, "删除", new View.OnClickListener() { @Override public void onClick(View v) { delete(f); } });
            }
            k.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        LinearLayout r = Ui.row(body);
        Ui.small(r, "刷新", new View.OnClickListener() { @Override public void onClick(View v) { thumbs.clear(); load(); } });
    }

    private void chooseRes(final Runnable then) {
        new AlertDialog.Builder(this).setTitle("Kindle 屏幕分辨率").setItems(SaverMaker.COMMON_NAME, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                res = SaverMaker.parse(SaverMaker.COMMON[w]);
                resWhy = "自己选的";
                render();
                if (then != null) then.run();
            }
        }).show();
    }

    private void delete(final KFile f) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        List<String> l = new ArrayList<String>();
        l.add(f.path);
        Ui.confirmFiles(this, "删除这张屏保？", "删了不能恢复：", l, "删除", new Runnable() {
            @Override public void run() {
                Ui.bg(SaverActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { fs.remove(f.path); return null; }
                    @Override void ok(Void v) { thumbs.remove(f.path); Ui.toast(SaverActivity.this, "已删除"); load(); }
                });
            }
        });
    }

    // ------------------------------------------------------------------ 制作
    private static final class Made { String name; File file; Bitmap preview; }

    @Override protected void onActivityResult(int req, int r, Intent data) {
        super.onActivityResult(req, r, data);
        if (req != REQ_IMG || r != RESULT_OK) return;
        final List<Uri> us = Downloads.uris(data);
        if (us.isEmpty() || res == null) return;
        final int W = res[0], H = res[1];
        final boolean fFit = fit, fBright = brighten, fContrast = contrast;
        final List<String> existing = new ArrayList<String>();
        if (savers != null) for (KFile f : savers) existing.add(f.name);
        Ui.bg(this, "正在制作屏保…", new Ui.Job<List<Made>>() {
            String errors = "";
            @Override List<Made> run() throws Exception {
                List<Made> out = new ArrayList<Made>();
                int i = 0;
                for (Uri u : us) {
                    i++;
                    say("正在制作屏保（" + i + "/" + us.size() + "）…");
                    String src = Lib.nameSize(SaverActivity.this, u)[0];
                    try {
                        byte[] png = make(u, W, H, fFit, fBright, fContrast);
                        Made m = new Made();
                        m.name = SaverMaker.outName(src, existing);
                        existing.add(m.name);
                        m.file = File.createTempFile("saver", ".png", getCacheDir());
                        FileOutputStream fo = new FileOutputStream(m.file);
                        fo.write(png);
                        fo.close();
                        m.preview = decodeSmall(png, 240);
                        out.add(m);
                    } catch (Throwable t) {
                        errors += src + "：" + (t instanceof OutOfMemoryError ? "图片太大，手机内存不够" : t.getMessage()) + "\n";
                    }
                }
                return out;
            }
            @Override void ok(List<Made> made) {
                if (!errors.isEmpty()) Ui.alert(SaverActivity.this, "有的图没做成", errors.trim());
                if (!made.isEmpty()) confirmWrite(made);
            }
        });
    }

    private byte[] make(Uri u, int W, int H, boolean fit, boolean bright, boolean contrast) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream in = Downloads.open(this, u);
        try { BitmapFactory.decodeStream(in, null, o); } finally { in.close(); }
        if (o.outWidth <= 0) throw new Exception("不是能识别的图片");
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = SaverMaker.sampleSize(o.outWidth, o.outHeight, W, H);
        o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
        in = Downloads.open(this, u);
        Bitmap src;
        try { src = BitmapFactory.decodeStream(in, null, o2); } finally { in.close(); }
        if (src == null) throw new Exception("图片解不开");
        Bitmap dst = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(dst);
        c.drawColor(Color.WHITE);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        int sw = src.getWidth(), sh = src.getHeight();
        if (fit) {
            int[] d = SaverMaker.fit(sw, sh, W, H);
            c.drawBitmap(src, new Rect(0, 0, sw, sh), new Rect(d[0], d[1], d[0] + d[2], d[1] + d[3]), p);
        } else {
            int[] s = SaverMaker.cover(sw, sh, W, H);
            c.drawBitmap(src, new Rect(s[0], s[1], s[0] + s[2], s[1] + s[3]), new Rect(0, 0, W, H), p);
        }
        src.recycle();
        int[] px = new int[W * H];
        dst.getPixels(px, 0, W, 0, 0, W, H);
        dst.recycle();
        byte[] gray = SaverMaker.gray(px, bright, contrast);
        px = null;
        return SaverMaker.png(gray, W, H);
    }

    private void confirmWrite(final List<Made> made) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(Ui.text(this, "要写进 Kindle 的 " + KPaths.SAVER + "/：", 15, Ui.SUB));
        for (Made m : made) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            ImageView iv = new ImageView(this);
            if (m.preview != null) iv.setImageBitmap(m.preview);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setBackgroundColor(0xFFDDDDDD);
            row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 90), Ui.dp(this, 120)));
            android.widget.TextView t = Ui.text(this, m.name + "\n" + Ui.size(m.file.length()), 15, Ui.INK);
            t.setPadding(Ui.dp(this, 12), 0, 0, 0);
            row.addView(t);
            box.addView(row);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("放进 Kindle？").setView(sv)
            .setNegativeButton("取消", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { for (Made m : made) m.file.delete(); } })
            .setPositiveButton("写入", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { write(made); } })
            .setCancelable(false).show();
    }

    private void write(final List<Made> made) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        Ui.ptask(this, "正在写进 Kindle…", new Ui.PJob() {
            @Override String run(Ui.Prog p) throws Exception {
                try {
                    int i = 0;
                    for (Made m : made) {
                        p.msg("正在写进 Kindle（" + (++i) + "/" + made.size() + "）" + m.name);
                        fs.write(KPaths.join(KPaths.SAVER, m.name), new FileInputStream(m.file), m.file.length(), p);
                    }
                } finally {
                    for (Made m : made) m.file.delete();
                }
                return "已放进 " + made.size() + " 张屏保。拔线后在 Kindle 的 VeraDroid 设置 › 屏保 里就能选到。";
            }
        }, new Runnable() { @Override public void run() { load(); } });
    }
}
