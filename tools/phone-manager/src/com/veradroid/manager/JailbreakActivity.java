package com.veradroid.manager;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.Health;
import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.UsbKind;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一键越狱向导（规则在 core/Jailbreak.java，和电脑助手同一套）：
 * 识别 → 选方法（认出机型和固件、只有一种能自动准备的方法时跳过）→ 自动准备（删 .bin、填满空间到约 70 MB、从官方地址下载越狱用的书放进 documents）
 * → 在 Kindle 上操作 → 等重启插回 → 检查 → 自动收尾（删占位文件、.bin、越狱用的书），直接进安装。
 * 能自动做的只有“准备”；越狱本身要用户在 Kindle 上点开书。进度存在 SharedPreferences，插拔线被系统切回首页也能接着做。
 */
public class JailbreakActivity extends Activity {
    static final int START = 0, METHOD = 1, PREP = 2, DEVICE = 3, WAIT = 4, CHECK = 5, AFTER = 6;
    static final String PREFS = "jb";

    private int step = START;
    private int model = -1;
    private String fw = "", fwDevice = "", methodId;
    private boolean scanned, scanning, sawGone, saidNo;
    /** 机型是从序列号认出来的（不是猜的）；跳过了选方法页；这次打开已经试过自动跳过；收尾在做 / 出错 */
    private boolean modelSure, skippedMethod, triedAuto, cleaning;
    private String cleanErr;
    private String scanErr;
    private List<Jailbreak.Entry> root = new ArrayList<Jailbreak.Entry>(), docs = new ArrayList<Jailbreak.Entry>();
    private long free = -1;
    private boolean rootOk;
    private Jailbreak.State state;
    private Jailbreak.After after;
    private String prepNote = "";
    private final AtomicBoolean cancel = new AtomicBoolean();

    // ------------------------------------------------------------------ 保存进度（插拔线时首页会被系统拉到前面）
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** 首页用：有没有做到一半（已经准备好、等在 Kindle 上操作 / 等检查）的越狱 */
    static boolean pending(Context c) { return prefs(c).getInt("step", START) >= DEVICE; }

    private void save() {
        SharedPreferences.Editor e = prefs(this).edit();
        e.putString("mid", model >= 0 ? Jailbreak.MODELS.get(model).id : "").putString("fw", fw).putString("method", methodId == null ? "" : methodId);
        e.putInt("step", step >= DEVICE ? step : START);
        e.apply();
    }

    private void saveBefore() {
        StringBuilder r = new StringBuilder(), d = new StringBuilder();
        for (Jailbreak.Entry x : root) r.append(x.name).append('\n');
        for (Jailbreak.Entry x : docs) d.append(x.name).append('\n');
        prefs(this).edit().putString("beforeRoot", r.toString()).putString("beforeDocs", d.toString()).putLong("at", System.currentTimeMillis()).apply();
    }

    private static List<String> lines(String s) {
        List<String> r = new ArrayList<String>();
        if (s == null) return r;
        for (String l : s.split("\n")) if (!l.isEmpty()) r.add(l);
        return r;
    }

    private void clearSaved() { prefs(this).edit().clear().apply(); }

    // ------------------------------------------------------------------ 生命周期
    private final BroadcastReceiver usb = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) {
                Conn.dropIfCable();
                if (step == WAIT) { sawGone = true; render(); }
            } else if (Conn.ACTION_USB_PERMISSION.equals(i.getAction()) && step == WAIT) {
                // 首页（还在后台）也会处理授权并连上；等一下再看，免得两边同时打开设备
                Ui.MAIN.postDelayed(new Runnable() { @Override public void run() { if (Conn.get() == null) reconnect(false); } }, 1500);
            }
        }
    };

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (step == WAIT) {
                Store s = Conn.get();
                if (s != null && s.cable() && sawGone) { sawGone = false; check(); return; }
                if (s == null && !sawGone) { sawGone = true; render(); }
            }
            Ui.MAIN.postDelayed(this, 1500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p = prefs(this);
        step = p.getInt("step", START);
        model = Jailbreak.indexOf(p.getString("mid", ""));
        fw = p.getString("fw", "");
        methodId = p.getString("method", "");
        if (methodId.isEmpty()) methodId = null;
        if (step >= DEVICE && methodId == null) step = START;
        if (step == CHECK || step == AFTER) step = WAIT;   // 重新打开时重新检查一次
        if (step == WAIT) sawGone = Conn.get() == null;
        refreshVera();
        IntentFilter f = new IntentFilter(Conn.ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            try { Context.class.getMethod("registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class).invoke(this, usb, f, 4); }
            catch (Exception e) { registerReceiver(usb, f); }
        } else registerReceiver(usb, f);
        Ui.MAIN.postDelayed(poll, 1500);
        render();
    }

    @Override protected void onDestroy() {
        Ui.MAIN.removeCallbacks(poll);
        try { unregisterReceiver(usb); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (step == WAIT && Conn.get() != null && Conn.get().cable() && sawGone) { sawGone = false; check(); }
    }

    private void go(int s) { step = s; save(); render(); }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { Ui.alert(this, "打不开浏览器", url); }
    }

    // ------------------------------------------------------------------ 读 Kindle
    private Store cable() {
        Store s = Conn.get();
        return s != null && s.cable() && s instanceof RootAccess ? s : null;
    }

    private void scan() {
        final Store s = cable();
        if (s == null || scanning) return;
        scanning = true;
        Ui.bg(this, null, new Ui.Job<Void>() {
            List<Jailbreak.Entry> r = new ArrayList<Jailbreak.Entry>(), d;
            String ver;
            long fr;
            boolean ok;
            @Override Void run() throws Exception {
                RootAccess ra = (RootAccess) s;
                ok = ra.hasRoot();
                if (ok) { r = ra.listRoot(); ver = ra.readText("system/version.txt", 300); }
                d = ra.listDocs();
                fr = s.free();
                return null;
            }
            @Override void ok(Void v) {
                scanning = false; scanned = true; scanErr = null;
                root = r; docs = d; free = fr; rootOk = ok;
                fwDevice = Jailbreak.parseFirmware(ver);
                if (fw.isEmpty()) fw = fwDevice;
                state = Jailbreak.detect(root, docs);
                if (s instanceof MtpStore) {
                    int i = Jailbreak.indexOf(Health.fromSerial(((MtpStore) s).serial()));
                    if (i >= 0 && model < 0) model = i;
                    modelSure = i >= 0 && model == i;
                }
                if (model < 0) model = Jailbreak.suggest(s instanceof MtpStore, Conn.usbModel);
                autoSkip();
                render();
            }
            @Override void fail(Activity a, Exception e) { scanning = false; scanErr = Ui.msg(e); render(); }
        });
    }

    private static boolean veraRefreshed;

    /** 后台从 kindlemodding.org/vera 刷新 Véra 固件表（上不了网就用内置的表，不提示） */
    private void refreshVera() {
        if (veraRefreshed) return;
        veraRefreshed = true;
        new Thread(new Runnable() { @Override public void run() {
            try {
                byte[] html = InstallActivity.download(Jailbreak.VERA_PAGE + "?t=" + System.currentTimeMillis(), 2 * 1024 * 1024);
                final java.util.Map<String, Jailbreak.VeraFw> t = Jailbreak.parseVeraPage(new String(html, "UTF-8"));
                if (t == null) return;
                Ui.MAIN.post(new Runnable() { @Override public void run() { Jailbreak.setVeraTable(t); if (!isFinishing() && step <= PREP) render(); } });
            } catch (Exception ignored) { veraRefreshed = false; }
        } }, "vera-table").start();
    }

    private String modelId() { return model >= 0 ? Jailbreak.MODELS.get(model).id : ""; }

    /** 认出了机型（序列号）和固件、只有一种能自动准备的方法：直接进准备页 */
    private void autoSkip() {
        if (triedAuto || step != START) return;
        triedAuto = true;
        if (!modelSure || fwDevice.isEmpty() || !rootOk || state == null || state.veradroid || state.jailbroken()) return;
        fw = fwDevice;
        List<String> auto = Jailbreak.autoOptions(Jailbreak.recommend(modelId(), fw));
        if (auto.size() != 1) return;
        methodId = auto.get(0);
        skippedMethod = true;
        step = PREP;
        save();
    }

    /** 从机型 / 固件页往下走：只有一种能自动准备的方法就直接去准备，否则去选方法 */
    private void next() {
        Jailbreak.Rec r = Jailbreak.recommend(modelId(), fw);
        List<String> auto = Jailbreak.autoOptions(r);
        if ("auto".equals(r.kind) && auto.size() == 1) { methodId = auto.get(0); skippedMethod = true; go(PREP); }
        else { methodId = null; skippedMethod = false; go(METHOD); }
    }

    // ------------------------------------------------------------------ 界面
    private void render() {
        if (step == WAIT) { waitPage(); return; }
        if (step == CHECK) { checkPage(); return; }
        if (step == AFTER) { afterPage(); return; }
        LinearLayout body = Ui.page(this, "一键越狱", true);
        stepBar(body);
        if (step == DEVICE) { devicePage(body); help(body); return; }   // 这一步本来就要拔线，不需要连着
        if (cable() == null) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, Conn.get() == null ? "请先用数据线把 Kindle 连到手机" : "现在是 Wi-Fi 连接，越狱向导要用数据线", 17, Ui.WARN));
            w.addView(Ui.text(this, "回到首页，用 OTG 线插上 Kindle，看到“已连接 Kindle”后再进来。能用 Wi-Fi 连上的 Kindle 已经装了 VeraDroid，不用再越狱。", 15, Ui.SUB));
            help(body);
            return;
        }
        if (!scanned) {
            if (scanErr != null) {
                LinearLayout w = Ui.card(body);
                w.addView(Ui.text(this, "读取 Kindle 出错：" + scanErr, 15, Ui.ERR));
                Ui.primary(body, "重试", new View.OnClickListener() { @Override public void onClick(View v) { scanErr = null; scan(); render(); } });
            } else {
                Ui.para(body, "正在查看 Kindle 的固件和存储…");
                scan();
            }
            help(body);
            return;
        }
        if (step == START) startPage(body);
        else if (step == METHOD) methodPage(body);
        else if (step == PREP) prepPage(body);
        help(body);
    }

    private void stepBar(LinearLayout body) {
        String[] n = { "识别", "选方法", "自动准备", "在 Kindle 上操作", "检查", "收尾" };
        int cur = step <= DEVICE ? step : step == AFTER ? 5 : 4;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length; i++) b.append(i == cur ? "【" + (i + 1) + " " + n[i] + "】" : (i + 1) + " " + n[i]).append(i < n.length - 1 ? " › " : "");
        Ui.para(body, b.toString()).setTextColor(Ui.SUB);
    }

    private void help(LinearLayout body) {
        LinearLayout r = Ui.row(body);
        Ui.small(r, "遇到问题看教程", new View.OnClickListener() { @Override public void onClick(View v) { open(Jailbreak.GUIDE); } });
        Ui.small(r, "kindlemodding.org（英文）", new View.OnClickListener() { @Override public void onClick(View v) { open("https://kindlemodding.org/jailbreaking/"); } });
    }

    private TextView bold(LinearLayout parent, String s, int color) {
        TextView t = Ui.text(this, s, 17, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(t);
        return t;
    }

    private Intent installIntent() { return new Intent(this, InstallActivity.class); }

    // ---- 1. 识别
    private void startPage(LinearLayout body) {
        if (state.veradroid) {
            LinearLayout k = Ui.card(body);
            bold(k, "这台 Kindle 已经装了 VeraDroid", Ui.OK);
            k.addView(Ui.text(this, "装得上 VeraDroid 说明已经越狱了，不用再越狱。", 15, Ui.SUB));
            Ui.primary(body, "去安装 / 更新", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(installIntent()); finish(); } });
        } else if (state.jailbroken()) {
            LinearLayout k = Ui.card(body);
            bold(k, "看起来已经越狱了", Ui.OK);
            StringBuilder sb = new StringBuilder("在 Kindle 里发现了越狱留下的东西：\n");
            for (int i = 0; i < Math.min(5, state.signs.size()); i++) sb.append("· ").append(state.signs.get(i).path()).append("（").append(state.signs.get(i).why).append("）\n");
            sb.append("可以直接第一次安装 VeraDroid。确定还没越狱的话，也可以继续下面的向导。");
            k.addView(Ui.text(this, sb.toString(), 15, Ui.INK));
            Ui.primary(body, "直接安装 VeraDroid", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(installIntent()); finish(); } });
        }
        if (!rootOk) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, "看不到 Kindle 的根目录（U 盘模式下你当时只选了 documents）。越狱准备要删根目录的更新包、写占位文件，请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层（能看到 documents 的那层）。", 15, Ui.WARN));
        }

        Ui.header(body, "第 1 步：你的 Kindle 是哪一款？");
        Ui.para(body, modelSure ? "从 Kindle 的序列号认出来是：" + Jailbreak.MODELS.get(model).name + "（不对可以改）" : "在 Kindle 的 ⋮ › 设置 › 设备选项 › 设备信息 里能看到型号。").setTextColor(Ui.SUB);
        for (int i = 0; i < Jailbreak.MODELS.size(); i++) {
            final int idx = i;
            Jailbreak.JbModel m = Jailbreak.MODELS.get(i);
            LinearLayout k = Ui.bigButton(body, m.name + (i == model ? "（已选）" : ""), m.hint.isEmpty() ? (m.mtp ? "数据线是 MTP" : "") : m.hint,
                new View.OnClickListener() { @Override public void onClick(View v) { model = idx; modelSure = false; render(); } });
            if (i == model) k.setBackground(Ui.round(0xFFE8EEF5, Ui.dp(this, 12), Ui.ACCENT));
        }

        Ui.header(body, "第 2 步：固件版本");
        Ui.para(body, fwDevice.isEmpty() ? "从 Kindle 里读不到固件版本，请照着 Kindle 上显示的填。" : "从 Kindle 的 system/version.txt 读到：" + fwDevice + "（不对可以改）").setTextColor(Ui.SUB);
        final EditText et = new EditText(this);
        et.setText(fw);
        et.setHint("例如 5.18.1 或 5.19.6");
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setTextSize(18);
        body.addView(et);
        Ui.para(body, "在哪看：Kindle 主页右上角 ⋮ › 设置 › 设备选项 › 设备信息，“固件版本”那一行（例如 Kindle 5.18.1）。要填全，比如 5.20.2.0.1。").setTextColor(Ui.SUB);
        Ui.primary(body, "下一步：看能用哪种方法", new View.OnClickListener() { @Override public void onClick(View v) {
            String f = Jailbreak.parseFirmware(et.getText().toString());
            if (model < 0) { Ui.alert(JailbreakActivity.this, "先选机型", "请在上面点选你的 Kindle。"); return; }
            if (f.isEmpty()) { Ui.alert(JailbreakActivity.this, "看不懂这个版本号", "请照着设备信息里的写，例如 5.18.1。"); return; }
            fw = f;
            next();
        } });
    }

    // ---- 2. 选方法
    private void methodPage(LinearLayout body) {
        final Jailbreak.Rec r = Jailbreak.recommend(modelId(), fw);
        if (!"auto".equals(r.kind) && !"guide".equals(r.kind)) {
            LinearLayout w = Ui.card(body);
            bold(w, "暂时没有能用的越狱方法", Ui.WARN);
            w.addView(Ui.text(this, r.reason, 15, Ui.INK));
            Ui.primary(body, "返回", new View.OnClickListener() { @Override public void onClick(View v) { go(START); } });
            return;
        }
        if (methodId == null) methodId = r.primary;
        Ui.para(body, "按 " + Jailbreak.MODELS.get(model).name + " + 固件 " + r.fw + "，能用的方法：");
        if (r.limited) Ui.para(body, "注意：SpiderCat 对这个机型只是“有限支持”，可能不成功。").setTextColor(Ui.ERR);
        List<String> ids = new ArrayList<String>(r.options);
        for (String other : Arrays.asList(Jailbreak.SPIDERCAT, Jailbreak.VERA)) if (!ids.contains(other)) ids.add(other);
        for (final String id : ids) {
            Jailbreak.Method m = Jailbreak.method(id);
            boolean rec = id.equals(r.primary), fits = r.options.contains(id);
            String title = m.name + (rec ? "（推荐）" : "") + (!fits ? "（按你的固件可能不适用）" : "") + (id.equals(methodId) ? " · 已选" : "");
            LinearLayout k = Ui.bigButton(body, title, "适用固件 " + m.range() + "\n" + m.autoText() + (m.desc.isEmpty() ? "" : "\n" + m.desc),
                new View.OnClickListener() { @Override public void onClick(View v) { methodId = id; render(); } });
            if (id.equals(methodId)) k.setBackground(Ui.round(0xFFE8EEF5, Ui.dp(this, 12), Ui.ACCENT));
        }
        final Jailbreak.Method m = Jailbreak.method(methodId);
        LinearLayout k = Ui.card(body);
        if (m.auto == Jailbreak.AUTO_GUIDE) {
            bold(k, m.name + "：请照教程手动做", Ui.INK);
            k.addView(Ui.text(this, m.desc + "\n这个方法的步骤本应用没法替你做。做完越狱后，回来点“我已经越狱了，去安装”。", 15, Ui.SUB));
            Ui.primary(body, "官网越狱指南（中文）", new View.OnClickListener() { @Override public void onClick(View v) { open(Jailbreak.GUIDE); } });
            LinearLayout row = Ui.row(body);
            Ui.small(row, m.name + " 原版教程（英文）", new View.OnClickListener() { @Override public void onClick(View v) { open(m.page); } });
            Ui.small(row, "我已经越狱了，去安装", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(installIntent()); } });
        } else {
            bold(k, "用 " + m.name, Ui.INK);
            k.addView(Ui.text(this, "接下来手机会：检查根目录的系统更新包、把空间填到只剩约 70 MB、从官方网站下载越狱用的书放进 Kindle。写入前会先问你。", 15, Ui.SUB));
            if (Jailbreak.VERA.equals(m.id)) {
                Jailbreak.VeraBook vb = Jailbreak.veraBook(modelId(), fw);
                if (vb != null && !vb.exact) k.addView(Ui.text(this, "Véra 的表里没有你的固件 " + fw + "，会用最接近的旧版本 " + vb.fw + " 的书，不保证成功。", 14, Ui.WARN));
            }
            Ui.primary(body, "下一步：准备 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { scanned = false; skippedMethod = false; go(PREP); } });
        }
        LinearLayout row = Ui.row(body);
        Ui.small(row, "上一步", new View.OnClickListener() { @Override public void onClick(View v) { go(START); } });
    }

    // ---- 3. 自动准备
    private List<String[]> books() {
        return Jailbreak.books(methodId, Jailbreak.VERA.equals(methodId) ? Jailbreak.veraBook(modelId(), fw) : null);
    }

    private void prepPage(LinearLayout body) {
        final Jailbreak.Method m = Jailbreak.method(methodId);
        final List<Jailbreak.Entry> bins = Jailbreak.binCleanup(root);
        final Jailbreak.FillPlan p = Jailbreak.fillerPlan(free);
        final Jailbreak.VeraBook vb = Jailbreak.VERA.equals(methodId) ? Jailbreak.veraBook(modelId(), fw) : null;
        final List<String[]> books = books();
        LinearLayout id = Ui.card(body);
        id.addView(Ui.text(this, (model >= 0 ? Jailbreak.MODELS.get(model).name : "") + " · 固件 " + fw + " · 用 " + m.name + (skippedMethod ? "（只有这一种能自动准备）" : ""), 15, Ui.INK));
        LinearLayout ir = Ui.row(id);
        Ui.small(ir, "换个方法", new View.OnClickListener() { @Override public void onClick(View v) { skippedMethod = false; go(METHOD); } });
        Ui.small(ir, "改机型 / 固件", new View.OnClickListener() { @Override public void onClick(View v) { skippedMethod = false; go(START); } });
        if (!rootOk) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, "看不到 Kindle 根目录，没法自动准备。请回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层，再回来。", 15, Ui.ERR));
            return;
        }
        if (Jailbreak.VERA.equals(methodId) && vb == null) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, "Véra 没有适合 " + (model >= 0 ? Jailbreak.MODELS.get(model).name : "这个机型") + " + 固件 " + fw + " 的书。请点“换个方法”或“改机型 / 固件”。", 15, Ui.ERR));
            return;
        }
        LinearLayout k = Ui.card(body);
        bold(k, "准备 Kindle（" + m.name + "）", Ui.INK);
        StringBuilder b = new StringBuilder();
        b.append("① 根目录的系统更新包：");
        if (bins.isEmpty()) b.append("没有，很好。\n");
        else { b.append("发现 ").append(bins.size()).append(" 个，会删掉：\n"); for (Jailbreak.Entry e : bins) b.append("    ").append(e.name).append(e.folder ? "（文件夹）" : "  " + Ui.size(e.size)).append('\n'); }
        b.append("\n② 剩余空间：").append(planText(p)).append("\n为什么要填满：越狱要求剩余空间只有 50–90 MB；同时让 Kindle 没地方下载系统更新，防止越狱前被自动升级。越狱成功后会帮你删掉占位文件。\n");
        b.append("\n③ 越狱用的书：从官方地址下载，放进 documents（本应用不自带越狱文件，每次都现下载）：");
        for (String[] bk : books) b.append("\n    ").append(bk[0]).append("  来源：").append(bk[1]);
        k.addView(Ui.text(this, b.toString(), 15, Ui.INK));
        if (vb != null && !vb.exact) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, "Véra 的表里没有你的固件 " + fw + "，用的是最接近的旧版本 " + vb.fw + " 的书，不保证成功。", 14, Ui.WARN));
        }
        if (!state.fillers.isEmpty()) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, "根目录里已经有上次留下的占位文件（" + state.fillers.size() + " 个，共 " + Ui.size(state.fillerBytes()) + "），剩余空间已经算上了它们。", 14, Ui.WARN));
            LinearLayout row = Ui.row(w);
            Ui.small(row, "删掉这些占位文件", new View.OnClickListener() { @Override public void onClick(View v) { removeFillers(false); } });
        }
        if (!"low".equals(p.action)) {
            Ui.primary(body, "开始准备", new View.OnClickListener() { @Override public void onClick(View v) {
                StringBuilder c = new StringBuilder("会对 Kindle 做这些事：\n");
                if (!bins.isEmpty()) { c.append("· 删除根目录里的"); for (Jailbreak.Entry e : bins) c.append(' ').append(e.name); c.append('\n'); }
                if ("fill".equals(p.action)) c.append("· 写入约 ").append(Ui.size(p.bytes)).append(" 的占位文件，写完剩约 70 MB（大约每 GB 要 1 分钟或更久，中途可以取消）\n");
                for (String[] bk : books) c.append("· 下载 ").append(bk[0]).append("（kindlemodding.org）放进 documents\n");
                c.append("\n不会动你的书。");
                Ui.confirm(JailbreakActivity.this, "确认写入 Kindle？", c.toString(), "开始", new Runnable() { @Override public void run() { prepare(books, bins, "fill".equals(p.action)); } });
            } });
        }
        LinearLayout row = Ui.row(body);
        Ui.small(row, "上一步", new View.OnClickListener() { @Override public void onClick(View v) { go(skippedMethod ? START : METHOD); } });
        Ui.small(row, "重新检查", new View.OnClickListener() { @Override public void onClick(View v) { scanned = false; render(); } });
    }

    private String planText(Jailbreak.FillPlan p) {
        if ("fill".equals(p.action)) return "现在剩 " + Ui.size(free) + "。要写入约 " + Ui.size(p.bytes) + " 的占位文件（" + p.parts.size() + " 个，放在根目录，名字是 VeraDroid-越狱占位….dat），写完剩约 70 MB。";
        if ("skip".equals(p.action)) return "现在剩 " + Ui.size(free) + "，已经在 50–90 MB 之间，不用填。";
        if ("low".equals(p.action)) return "现在只剩 " + Ui.size(free) + "，不到 50 MB，越狱时空间太少也会失败。请先在“传书”里删掉几本书，让剩余空间在 60–80 MB，然后点“重新检查”。";
        return "读不到剩余空间，没法自动填充。请自己确认 Kindle 剩余空间在 50–90 MB 之间（设置 › 设备选项 › 设备信息）。";
    }

    /** 带“取消”按钮的进度框 + 后台线程 */
    private void prepare(final List<String[]> books, final List<Jailbreak.Entry> bins, final boolean doFill) {
        final Store s = cable();
        if (s == null) { Ui.alert(this, "数据线断开了", "请重新插好 Kindle，回首页看到“已连接”后再来。"); return; }
        final RootAccess ra = (RootAccess) s;
        cancel.set(false);
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.setMessage("开始…");
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { cancel.set(true); Ui.toast(JailbreakActivity.this, "正在取消（要等当前这一块写完）…"); }
        });
        pd.show();
        new Thread(new Runnable() {
            void say(final String t, final int pct) { Ui.MAIN.post(new Runnable() { @Override public void run() { if (pd.isShowing()) { pd.setMessage(t); pd.setProgress(pct); } } }); }
            void checkCancel() throws IOException { if (cancel.get()) throw new IOException("已取消"); }
            @Override public void run() {
                Exception err = null;
                final StringBuilder note = new StringBuilder();
                try {
                    // 越狱前 USB 里能看到的东西，重启后对比
                    root = ra.listRoot();
                    docs = ra.listDocs();
                    List<String> allowed = new ArrayList<String>();
                    for (Jailbreak.Entry e : Jailbreak.binCleanup(root)) allowed.add(e.name);
                    for (Jailbreak.Entry e : bins) {
                        if (!allowed.contains(e.name)) continue;
                        say("正在删除 " + e.name + "…", 2);
                        ra.deleteRoot(e.name);
                        note.append("已删除 ").append(e.name).append("。");
                    }
                    if (doFill) fill(s, ra);
                    checkCancel();
                    int bi = 0;
                    for (String[] bk : books) {
                        checkCancel();
                        String name = bk[0], url = bk[1];
                        say("正在从 kindlemodding.org 下载 " + name + "…", 88 + 5 * bi);
                        byte[] book;
                        try { book = InstallActivity.download(url + "?t=" + System.currentTimeMillis(), 8 * 1024 * 1024); }
                        catch (IOException e) { throw new IOException("从官方地址下载 " + name + " 失败（" + Ui.msg(e) + "）。请检查手机能不能上网，地址：" + url); }
                        if (!Jailbreak.looksLikeBook(book)) throw new IOException("下载到的 " + name + " 不对（可能是网页或被拦截了），地址：" + url);
                        say("正在把 " + name + " 放进 Kindle 的 documents…", 90 + 5 * bi);
                        s.put(name, new ByteArrayInputStream(book), book.length, true, null);
                        if (!s.exists(name)) throw new IOException("放进去以后在 Kindle 上没找到 " + name + "，请重试");
                        note.append("已放进 documents：").append(name).append("（来自 ").append(url).append("）。");
                        bi++;
                    }
                    free = s.free();
                    if (free >= 0) note.append("现在剩余空间：").append(Ui.size(free)).append("。");
                } catch (Exception e) { err = e; }
                final Exception fe = err;
                Ui.MAIN.post(new Runnable() { @Override public void run() {
                    try { pd.dismiss(); } catch (Exception ignored) { }
                    if (isFinishing()) return;
                    if (fe == null) { prepNote = note.toString(); saveBefore(); go(DEVICE); return; }
                    String msg = Ui.msg(fe);
                    if (msg.contains("取消")) msg = "已取消。已经写进去的占位文件还在根目录，可以点“重新检查”后删掉，或者再点“开始准备”继续。";
                    scanned = false;
                    Ui.alert(JailbreakActivity.this, "没做完", msg);
                    render();
                } });
            }

            /** 填到约 70 MB；最多调 4 轮（文件系统开销会让实际剩余和算的不一样） */
            void fill(Store s, RootAccess ra) throws Exception {
                long total = 0, written = 0;
                for (int round = 0; round < 4; round++) {
                    checkCancel();
                    if (round > 0) Thread.sleep(1500);
                    long fr = s.free();
                    Jailbreak.FillPlan p = Jailbreak.fillerPlan(fr);
                    List<Jailbreak.Entry> r = ra.listRoot();
                    if ("skip".equals(p.action) || "unknown".equals(p.action)) return;
                    if ("low".equals(p.action)) {
                        Jailbreak.Entry last = null;
                        for (Jailbreak.Entry e : r) if (Jailbreak.isFiller(e.name) && (last == null || Jailbreak.fillerIndex(e.name) > Jailbreak.fillerIndex(last.name))) last = e;
                        if (last == null) return;
                        say("剩余空间低于 50 MB，正在调小占位文件…", 80);
                        ra.deleteRoot(last.name);
                        written = Math.max(0, written - last.size);
                        continue;
                    }
                    total = written + p.bytes;
                    List<String> names = new ArrayList<String>();
                    for (Jailbreak.Entry e : r) names.add(e.name);
                    List<String> use = Jailbreak.nextFillerNames(names, p.parts.size());
                    for (int i = 0; i < p.parts.size(); i++) {
                        checkCancel();
                        final long base = written, tot = total;
                        final String nm = use.get(i);
                        say("正在写入占位文件 " + nm + "（" + Ui.size(base) + " / " + Ui.size(tot) + "）…", 5 + (int) (80 * base / Math.max(1, tot)));
                        ra.writeZeros(nm, p.parts.get(i), new KindleApi.Progress() {
                            @Override public void update(long done, long t) { say("正在写入占位文件 " + nm + "（" + Ui.size(base + done) + " / " + Ui.size(tot) + "）…", 5 + (int) (80 * (base + done) / Math.max(1, tot))); }
                        }, cancel);
                        written = base + p.parts.get(i);
                    }
                }
            }
        }, "jb-prep").start();
    }

    private void removeFillers(final boolean finish) {
        final Store s = cable();
        if (s == null) return;
        Ui.confirm(this, "删除占位文件？", "删掉根目录里的 VeraDroid-越狱占位*.dat，空间会恢复。" + (finish ? "" : "\n\n注意：空间恢复后 Kindle 联网时可能会自动下载系统更新；还想越狱的话可以先打开飞行模式。"), "删除", new Runnable() { @Override public void run() {
            Ui.bg(JailbreakActivity.this, "正在删除…", new Ui.Job<Integer>() {
                @Override Integer run() throws Exception {
                    RootAccess ra = (RootAccess) s;
                    int n = 0;
                    for (Jailbreak.Entry e : ra.listRoot()) if (Jailbreak.isFiller(e.name)) { ra.deleteRoot(e.name); n++; }
                    return n;
                }
                @Override void ok(Integer n) {
                    Ui.toast(JailbreakActivity.this, "已删除 " + n + " 个占位文件");
                    if (finish) { clearSaved(); step = START; scanned = false; finish(); }
                    else { scanned = false; render(); }
                }
            });
        } });
    }

    // ---- 4. 在 Kindle 上操作
    private void devicePage(LinearLayout body) {
        Jailbreak.Method m = Jailbreak.method(methodId);
        LinearLayout k = Ui.card(body);
        bold(k, "手机这边准备好了，接下来在 Kindle 上操作", Ui.OK);
        if (!prepNote.isEmpty()) k.addView(Ui.text(this, prepNote, 14, Ui.SUB));
        String[] steps = Jailbreak.SPIDERCAT.equals(m.id) ? new String[] {
            "拔掉数据线。",
            "在 Kindle 上打开 Wi-Fi 并连上网络（关掉飞行模式）。整个过程都要保持联网。",
            "回到书库，打开刚放进去的书「spidercat」（封面可能是空白的，正常）。",
            "页面可能空白几秒，然后文字会从上往下滚动。中途弹出 “application error”（应用程序错误）之类的提示，不用管。",
            "最后屏幕显示 “Restarting Kindle”，Kindle 会自己重启。",
            "重启完、回到书库后，把数据线插回手机，这里会自动检查。" } : new String[] {
            "拔掉数据线。",
            "在 Kindle 上打开 Wi-Fi 并连上网络（关掉飞行模式）。整个过程都要保持联网。",
            "回到书库，打开「Font Calibration」（fontcal）这本书。点屏幕上方调出菜单 › Aa：字体选 Bookerly，粗细（Bold）选 0，字号调到最大，行距（Spacing）选 2（没有这个选项就在“版式”里选中等）。",
            "还在 Aa 里，切到“主题” › 保存当前设置（存成一个新主题）。",
            "回到书库，打开 Véra 书「" + veraName() + "」。Kindle 的界面会自己重新启动。",
            "界面重启完、回到书库后，把数据线插回手机，这里会自动检查。" };
        for (int i = 0; i < steps.length; i++) step(body, i + 1, steps[i]);
        Ui.para(body, "根目录里的 VeraDroid-越狱占位.dat 是我们放的占位文件：它让 Kindle 没地方下载系统更新，防止越狱前被自动升级。越狱成功后这里会帮你删掉，在那之前别删。").setTextColor(Ui.SUB);
        if (Jailbreak.SPIDERCAT.equals(m.id)) Ui.para(body, "如果书里最后一行显示 abort:no-firm，说明机型或固件对不上，回到这里换方法。打开书后什么都没发生：确认 Wi-Fi 连着，再打开一次。").setTextColor(Ui.SUB);
        Ui.primary(body, "我去 Kindle 上操作了，等它重启", new View.OnClickListener() { @Override public void onClick(View v) { sawGone = Conn.get() == null; go(WAIT); } });
        LinearLayout row = Ui.row(body);
        Ui.small(row, "返回准备", new View.OnClickListener() { @Override public void onClick(View v) { scanned = false; go(PREP); } });
    }

    private String veraName() {
        Jailbreak.VeraBook vb = Jailbreak.veraBook(modelId(), fw);
        return vb == null ? "Véra" : vb.name.replace(".azw3", "");
    }

    private void step(LinearLayout body, int n, String text) {
        TextView t = Ui.text(this, n + ". " + text, 16, Ui.INK);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        body.addView(t);
    }

    // ---- 5. 等重启、检查
    private void waitPage() {
        LinearLayout body = Ui.page(this, "一键越狱", true);
        stepBar(body);
        LinearLayout k = Ui.card(body);
        bold(k, "等 Kindle 重启回来…", Ui.INK);
        k.addView(Ui.text(this, "1. 照上一页的步骤在 Kindle 上操作。\n2. Kindle 重启完、回到书库后，把数据线插回手机（新款 Kindle 要解锁屏幕，手机弹窗点“允许”）。\n3. 连上后这里会自动检查。", 15, Ui.INK));
        boolean on = Conn.get() != null && Conn.get().cable();
        k.addView(Ui.text(this, on ? "现在 Kindle 还连着手机。操作前请先拔线；如果你一直没拔线，等 Kindle 重启完点“检查”。" : "现在 Kindle 没连着手机。", 14, Ui.SUB));
        Ui.primary(body, on ? "Kindle 已经连回来了，检查" : "重新识别数据线", new View.OnClickListener() { @Override public void onClick(View v) {
            if (Conn.get() != null && Conn.get().cable()) check(); else reconnect(true);
        } });
        LinearLayout row = Ui.row(body);
        Ui.small(row, "返回上一步", new View.OnClickListener() { @Override public void onClick(View v) { go(DEVICE); } });
        Ui.small(row, "放弃这次越狱", new View.OnClickListener() { @Override public void onClick(View v) { clearSaved(); finish(); } });
        help(body);
    }

    /** 插回来以后连上 Kindle（首页在后台通常已经处理了；这里是兜底） */
    private void reconnect(boolean report) {
        if (Conn.get() != null) { check(); return; }
        final UsbDevice d = Conn.findKindle(this);
        if (d == null) { if (report) Ui.toast(this, "还没检测到 Kindle，请插好线、解锁 Kindle 屏幕"); return; }
        int kind = Conn.kind(d);
        if (kind == UsbKind.MTP) {
            if (!Conn.hasPermission(this, d)) { Conn.askPermission(this, d); return; }
            Ui.bg(this, "正在连接 Kindle…", new Ui.Job<MtpStore>() {
                @Override MtpStore run() throws Exception { return MtpStore.open(JailbreakActivity.this, d); }
                @Override void ok(MtpStore s) { if (Conn.get() == null) { Conn.set(s); Conn.usbModel = s.model(); } else s.close(); check(); }
            });
        } else if (kind == UsbKind.MASS) {
            final Uri t = Conn.savedTree(this);
            if (t == null) { Ui.alert(this, "U 盘模式", "请回首页点“选择 Kindle 文件夹”选中 Kindle，再回到这里。"); return; }
            Ui.bg(this, "正在打开 Kindle…", new Ui.Job<SafStore>() {
                @Override SafStore run() throws Exception { return SafStore.open(JailbreakActivity.this, t); }
                @Override void ok(SafStore s) { if (Conn.get() == null) Conn.set(s); check(); }
            });
        }
    }

    private void check() {
        final Store s = cable();
        if (s == null) { render(); return; }
        step = CHECK;
        save();
        final SharedPreferences p = prefs(this);
        Ui.bg(this, "正在检查越狱结果…", new Ui.Job<Jailbreak.After>() {
            @Override Jailbreak.After run() throws Exception {
                RootAccess ra = (RootAccess) s;
                root = ra.hasRoot() ? ra.listRoot() : new ArrayList<Jailbreak.Entry>();
                docs = ra.listDocs();
                free = s.free();
                return Jailbreak.judgeAfter(lines(p.getString("beforeRoot", "")), lines(p.getString("beforeDocs", "")), root, docs);
            }
            @Override void ok(Jailbreak.After a) { after = a; saidNo = false; render(); }
            @Override void fail(Activity act, Exception e) { after = null; Ui.alert(act, "检查出错", Ui.msg(e)); step = WAIT; render(); }
        });
    }

    private void checkPage() {
        LinearLayout body = Ui.page(this, "一键越狱", true);
        stepBar(body);
        if (after == null) { Ui.para(body, "正在检查…"); return; }
        if ("yes".equals(after.verdict)) {
            LinearLayout k = Ui.card(body);
            bold(k, "看起来越狱成功了", Ui.OK);
            StringBuilder b = new StringBuilder("重启后 Kindle 里多了越狱留下的东西：\n");
            for (Jailbreak.Sign sg : after.fresh) b.append("· ").append(sg.path()).append("（").append(sg.why).append("）\n");
            k.addView(Ui.text(this, b.toString(), 15, Ui.INK));
            Ui.MAIN.post(new Runnable() { @Override public void run() { if (step == CHECK) go(AFTER); } });
        } else {
            LinearLayout k = Ui.card(body);
            bold(k, "从手机这边看不出来是否成功", Ui.INK);
            StringBuilder b = new StringBuilder("新的越狱方法不一定会在 USB 存储里留下文件，所以要问你一下。");
            if (!after.newRoot.isEmpty()) b.append("\n重启后根目录多了：").append(after.newRoot);
            if (!after.state.signs.isEmpty()) { b.append("\n发现的越狱痕迹："); for (Jailbreak.Sign sg : after.state.signs) b.append(sg.name).append(' '); }
            k.addView(Ui.text(this, b.toString(), 14, Ui.SUB));
            bold(k, Jailbreak.VERA.equals(methodId) ? "打开 Véra 书以后，Kindle 的界面有没有自己重新启动？" : "Kindle 屏幕上有没有出现过 “Restarting Kindle”，然后自己重启了？", Ui.INK);
            LinearLayout row = Ui.row(k);
            Ui.small(row, "有", new View.OnClickListener() { @Override public void onClick(View v) { go(AFTER); } });
            Ui.small(row, "没有", new View.OnClickListener() { @Override public void onClick(View v) { saidNo = true; render(); } });
            if (saidNo) {
                LinearLayout w = Ui.card(body);
                bold(w, "没成功，可以这样排查", Ui.WARN);
                StringBuilder t = new StringBuilder();
                t.append("· Wi-Fi 要一直开着、能上网（打开书之前就要连上）。\n");
                t.append("· 剩余空间要在 50–90 MB 之间（现在：").append(Ui.size(free)).append("）。\n");
                t.append("· 根目录不能有 .bin 更新包（现在：");
                if (after.bins.isEmpty()) t.append("没有"); else for (Jailbreak.Entry e : after.bins) t.append(e.name).append(' ');
                t.append("）。\n");
                t.append(Jailbreak.VERA.equals(methodId) ? "· Véra 书要和你的机型、固件对得上（现在用的是 " + veraName() + "）；Font Calibration 的设置和“保存主题”要做全。" : "· 书里最后一行是 abort:no-firm：机型或固件不对，回去改固件或换方法。");
                w.addView(Ui.text(this, t.toString(), 15, Ui.INK));
                Ui.primary(body, "再试一次", new View.OnClickListener() { @Override public void onClick(View v) { scanned = false; go(PREP); } });
                LinearLayout r2 = Ui.row(body);
                Ui.small(r2, "换个方法", new View.OnClickListener() { @Override public void onClick(View v) { scanned = false; go(METHOD); } });
                Ui.small(r2, "先不越狱了（删掉占位文件）", new View.OnClickListener() { @Override public void onClick(View v) { removeFillers(true); } });
            }
        }
        help(body);
    }

    // ---- 6. 收尾（自动做，不再单独确认）：删占位文件、根目录 .bin、documents 里越狱用的书，然后进安装
    private void afterPage() {
        LinearLayout body = Ui.page(this, "一键越狱", true);
        stepBar(body);
        LinearLayout k = Ui.card(body);
        bold(k, "越狱完成，正在收尾", Ui.OK);
        k.addView(Ui.text(this, "自动删掉：越狱占位文件 VeraDroid-越狱占位*.dat、根目录的系统更新包（*.bin / update.bin.tmp.partial）、documents 里越狱用的书（spidercat / fontcal / Véra 书和它们的 .sdr）。删完直接进入“安装 VeraDroid”。", 15, Ui.INK));
        if (cleanErr != null) {
            k.addView(Ui.text(this, "收尾没做完：" + cleanErr, 15, Ui.ERR));
            Ui.primary(body, "再试一次", new View.OnClickListener() { @Override public void onClick(View v) { cleanErr = null; render(); } });
            LinearLayout row = Ui.row(body);
            Ui.small(row, "先不删，直接去安装", new View.OnClickListener() { @Override public void onClick(View v) { clearSaved(); startActivity(installIntent()); finish(); } });
        } else if (!cleaning) cleanUp();
        Ui.para(body, "如果装的时候书库里看不到 VeraDroid 的安装入口（.sh 脚本），请看官网越狱指南里“免插电脑装软件 / 插件搭配”两章。").setTextColor(Ui.SUB);
        help(body);
    }

    private void cleanUp() {
        final Store s = cable();
        if (s == null) { cleanErr = "数据线断开了，请重新插好 Kindle。"; render(); return; }
        cleaning = true;
        Ui.bg(this, "正在收尾…", new Ui.Job<String>() {
            @Override String run() throws Exception {
                RootAccess ra = (RootAccess) s;
                StringBuilder done = new StringBuilder();
                int fillers = 0;
                if (ra.hasRoot()) {
                    List<Jailbreak.Entry> r = ra.listRoot();
                    for (Jailbreak.Entry e : Jailbreak.binCleanup(r)) { ra.deleteRoot(e.name); done.append(e.name).append('\n'); }
                    for (Jailbreak.Entry e : r) if (Jailbreak.isFiller(e.name)) { ra.deleteRoot(e.name); fillers++; }
                }
                if (fillers > 0) done.append("占位文件 ").append(fillers).append(" 个\n");
                for (Jailbreak.Entry e : Jailbreak.jbBookCleanup(ra.listDocs())) {
                    if (s instanceof Fs) ((Fs) s).remove("documents/" + e.name);
                    else continue;
                    done.append("documents/").append(e.name).append('\n');
                }
                return done.toString().trim();
            }
            @Override void ok(String done) {
                cleaning = false;
                clearSaved();
                Ui.toast(JailbreakActivity.this, done.isEmpty() ? "收尾完成，没有要删的" : "已删除：" + done.replace('\n', '、'));
                startActivity(installIntent());
                finish();
            }
            @Override void fail(Activity a, Exception e) { cleaning = false; cleanErr = Ui.msg(e); render(); }
        });
    }
}
