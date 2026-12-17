package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KindleApi;

import java.util.List;
import java.util.Map;

/** Wi-Fi 连上后的常用管理：概况、截屏、应用、亮度、重启、日志、诊断上传，其余进完整管理网页。 */
public class AdminActivity extends Activity {
    private KindleApi api;
    private Map<String, Object> ov;
    private List<Object> apps;
    private Bitmap shot;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store s = Conn.get();
        if (s instanceof WifiStore) api = ((WifiStore) s).api;
        render();
        if (api != null) loadOverview();
    }

    private void loadOverview() {
        Ui.bg(this, "正在读取 Kindle 概况…", new Ui.Job<Map<String, Object>>() {
            @Override Map<String, Object> run() throws Exception { return api.get("/api/overview"); }
            @Override void ok(Map<String, Object> m) { ov = m; render(); }
        });
    }

    private static String kv(Map<String, Object> m, String k) { return Json.str(m, k, ""); }

    private void render() {
        LinearLayout body = Ui.page(this, "Kindle 管理", true);
        if (api == null) {
            Ui.para(body, "这里的功能要用 Wi-Fi 连接 Kindle（数据线连着时 VeraDroid 没在运行）。");
            Ui.primary(body, "用 Wi-Fi 连接", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(AdminActivity.this, WifiActivity.class)); finish(); } });
            return;
        }
        Ui.header(body, "概况");
        LinearLayout c = Ui.card(body);
        if (ov == null) c.addView(Ui.text(this, "还没读到。", 15, Ui.SUB));
        else {
            Map<String, Object> h = Json.obj(ov.get("hostinfo"));
            Map<String, Object> st = Json.obj(ov.get("status"));
            Map<String, Object> lib = Json.obj(ov.get("kindleLib"));
            StringBuilder sb = new StringBuilder();
            line(sb, "机型", kv(h, "model"));
            line(sb, "Kindle 固件", kv(h, "firmware").replaceAll("\\s*\\(.*\\)$", ""));
            line(sb, "VeraDroid", kv(h, "vdversion"));
            line(sb, "桌面应用", kv(ov, "home"));
            line(sb, "Android", kv(ov, "android"));
            String bat = kv(st, "battery");
            if (!bat.isEmpty()) line(sb, "电量", bat + "%" + ("1".equals(kv(st, "charging")) ? "（充电中）" : ""));
            line(sb, "IP 地址", kv(st, "lanip"));
            if (lib != null && Json.num(lib, "total", 0) > 0) line(sb, "Kindle 存储", "剩 " + Ui.size(Json.num(lib, "free", -1)) + " / 共 " + Ui.size(Json.num(lib, "total", -1)));
            if (Json.bool(ov, "hostBusy", false)) sb.append("（Kindle 正忙，部分信息稍后刷新才有）");
            c.addView(Ui.text(this, sb.toString().trim(), 15, Ui.INK));
        }
        LinearLayout r0 = Ui.row(c);
        Ui.small(r0, "刷新", new View.OnClickListener() { @Override public void onClick(View v) { loadOverview(); } });

        // 亮度
        Map<String, Object> st = ov == null ? null : Json.obj(ov.get("status"));
        if (st != null && "1".equals(kv(st, "haslight"))) {
            Ui.header(body, "前光亮度");
            LinearLayout lc = Ui.card(body);
            final int max = (int) Json.num(st, "lightmax", 24);
            final TextView lt = Ui.text(this, "亮度 " + kv(st, "light") + " / " + max, 15, Ui.INK);
            lc.addView(lt);
            SeekBar sb = new SeekBar(this);
            sb.setMax(max);
            sb.setProgress((int) Json.num(st, "light", 0));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean u) { lt.setText("亮度 " + p + " / " + max); }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(final SeekBar s) {
                    Ui.bg(AdminActivity.this, null, new Ui.Job<Map<String, Object>>() {
                        @Override Map<String, Object> run() throws Exception { return api.post("/api/sys/light", Json.map("what", "light", "value", (long) s.getProgress())); }
                        @Override void ok(Map<String, Object> m) { Ui.toast(AdminActivity.this, Json.bool(m, "ok", false) ? "已调整" : Json.str(m, "msg", "没成功")); }
                    });
                }
            });
            lc.addView(sb);
        }

        Ui.header(body, "截屏");
        LinearLayout sc = Ui.card(body);
        if (shot != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(shot);
            iv.setAdjustViewBounds(true);
            sc.addView(iv);
        }
        LinearLayout rs = Ui.row(sc);
        Ui.small(rs, shot == null ? "看看 Kindle 屏幕" : "再截一张", new View.OnClickListener() { @Override public void onClick(View v) { screenshot(); } });

        Ui.header(body, "应用");
        LinearLayout ac = Ui.card(body);
        if (apps == null) {
            LinearLayout ra = Ui.row(ac);
            Ui.small(ra, "列出已装的应用", new View.OnClickListener() { @Override public void onClick(View v) { loadApps(); } });
        } else {
            if (apps.isEmpty()) ac.addView(Ui.text(this, "没有自己装的应用。", 15, Ui.SUB));
            for (Object o : apps) {
                final Map<String, Object> a = Json.obj(o);
                if (a == null) continue;
                TextView t = Ui.text(this, kv(a, "label") + "  " + kv(a, "version"), 16, Ui.INK);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setPadding(0, Ui.dp(this, 8), 0, 0);
                ac.addView(t);
                ac.addView(Ui.text(this, kv(a, "pkg"), 12, Ui.SUB));
                LinearLayout ra = Ui.row(ac);
                Ui.small(ra, "在 Kindle 上打开", new View.OnClickListener() { @Override public void onClick(View v) { simple("/api/open", Json.map("pkg", kv(a, "pkg")), "已打开"); } });
                Ui.small(ra, "卸载", new View.OnClickListener() { @Override public void onClick(View v) {
                    Ui.confirm(AdminActivity.this, "卸载 " + kv(a, "label") + "？", "应用和它的数据会从 Kindle 上删掉。", "卸载", new Runnable() {
                        @Override public void run() { simple("/api/uninstall", Json.map("pkg", kv(a, "pkg")), "已开始卸载，稍后刷新列表看看"); }
                    });
                } });
            }
        }

        Ui.header(body, "维护");
        Ui.bigButton(body, "看日志", "VeraDroid 最近的运行日志", new View.OnClickListener() { @Override public void onClick(View v) { log(); } });
        Ui.bigButton(body, "上传诊断信息", "出问题时上传给开发者，会得到一个编号（不含书、Wi-Fi 密码和账号）", new View.OnClickListener() { @Override public void onClick(View v) { diag(); } });
        Ui.bigButton(body, "重启 VeraDroid", "安卓卡住时用；大约半分钟", new View.OnClickListener() { @Override public void onClick(View v) {
            Ui.confirm(AdminActivity.this, "重启 VeraDroid？", "Kindle 上正在用的应用会被关掉。重启后传书服务需要重新打开。", "重启", new Runnable() {
                @Override public void run() { simple("/api/sys/restart", null, "已发出重启"); }
            });
        } });
        Ui.bigButton(body, "回到原生 Kindle", "退出 VeraDroid，回到 Kindle 自己的书库", new View.OnClickListener() { @Override public void onClick(View v) {
            Ui.confirm(AdminActivity.this, "回到原生 Kindle？", "VeraDroid 会退出，传书服务也会断开。", "确定", new Runnable() {
                @Override public void run() { simple("/api/sys/exit", null, "已发出"); }
            });
        } });
        Ui.header(body, "更多");
        Ui.bigButton(body, "打开完整管理网页", "文件管理、主题、蓝牙、SSH、显示设置……网页能做的都在这里", new View.OnClickListener() { @Override public void onClick(View v) {
            startActivity(new Intent(AdminActivity.this, WebActivity.class));
        } });
    }

    private static void line(StringBuilder sb, String k, String v) { if (v != null && v.length() > 0) sb.append(k).append("：").append(v).append('\n'); }

    private void simple(final String path, final Map<String, Object> body, final String okMsg) {
        Ui.bg(this, "请稍候…", new Ui.Job<Map<String, Object>>() {
            @Override Map<String, Object> run() throws Exception { return api.post(path, body); }
            @Override void ok(Map<String, Object> m) {
                if (Json.bool(m, "ok", false)) Ui.toast(AdminActivity.this, Json.str(m, "msg", okMsg));
                else Ui.alert(AdminActivity.this, "没成功", Json.str(m, "msg", "Kindle 拒绝了"));
            }
        });
    }

    private void screenshot() {
        Ui.bg(this, "正在截屏…", new Ui.Job<Bitmap>() {
            @Override Bitmap run() throws Exception {
                byte[] b = api.getBytes("/api/screenshot?t=" + System.currentTimeMillis(), 16 * 1024 * 1024);
                Bitmap bm = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bm == null) throw new Exception("截屏图片打不开");
                return bm;
            }
            @Override void ok(Bitmap bm) { shot = bm; render(); }
        });
    }

    private void loadApps() {
        Ui.bg(this, "正在读取应用…", new Ui.Job<List<Object>>() {
            @Override List<Object> run() throws Exception { return Json.arr(api.get("/api/apps").get("apps")); }
            @Override void ok(List<Object> a) { apps = a; render(); }
        });
    }

    private void log() {
        Ui.bg(this, "正在读取日志…", new Ui.Job<String>() {
            @Override String run() throws Exception {
                Map<String, Object> m = api.get("/api/log?n=200&which=main");
                if (!Json.bool(m, "ok", false)) throw new Exception(Json.str(m, "msg", "读不到日志"));
                return Json.str(m, "text", "");
            }
            @Override void ok(String t) {
                LinearLayout body = Ui.page(AdminActivity.this, "日志（最近 200 行）", true);
                TextView tv = Ui.text(AdminActivity.this, t.isEmpty() ? "（空）" : t, 11, Ui.INK);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextIsSelectable(true);
                body.addView(tv);
            }
        });
    }

    private void diag() {
        Ui.bg(this, "正在收集并上传诊断信息（最多 3 分钟）…", new Ui.Job<String>() {
            @Override String run() throws Exception {
                Map<String, Object> m = api.post("/api/diag/upload", null);
                long since = Json.num(m, "since", System.currentTimeMillis());
                for (int i = 0; i < 90; i++) {
                    Thread.sleep(2000);
                    Map<String, Object> r = api.get("/api/diag/result");
                    if (Json.num(r, "time", 0) >= since - 2000 && r.containsKey("r_ok")) {
                        if ("1".equals(Json.str(r, "r_ok", ""))) return Json.str(r, "r_id", "");
                        throw new Exception("上传失败：" + Json.str(r, "r_error", "原因不明"));
                    }
                }
                throw new Exception("等了 3 分钟还没上传完，稍后在完整管理网页里看看结果。");
            }
            @Override void ok(String id) { Ui.alert(AdminActivity.this, "已上传", "诊断编号：" + id + "\n\n把这个编号发给开发者就能查到。"); }
        });
    }
}
