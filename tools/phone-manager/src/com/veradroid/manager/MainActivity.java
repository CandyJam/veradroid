package com.veradroid.manager;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.UsbKind;

import java.util.Map;

/** 首页：连接状态 + 各功能入口。插上 Kindle 自动识别。 */
public class MainActivity extends Activity {
    private boolean asking;
    private long freeBytes = -1;
    private boolean triedWifi;
    /** 数据线连着时看到的 Kindle 状态（有没有 VeraDroid、像不像越狱过），决定首页的主按钮 */
    private Jailbreak.State kstate;
    private Store kstateFor;
    private boolean kscanning;

    private final BroadcastReceiver usb = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Conn.ACTION_USB_PERMISSION.equals(a)) {
                asking = false;
                UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (d != null && i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) openMtp(d);
                else { Conn.usbNote = "没有允许访问 Kindle。点“重新识别数据线”再试一次，弹窗里选“允许”。"; render(); }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(a)) {
                Conn.dropIfCable();
                Conn.usbKind = UsbKind.NONE;
                Conn.usbNote = "";
                render();
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(a)) {
                detect();
            }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        IntentFilter f = new IntentFilter(Conn.ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            try { Context.class.getMethod("registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class).invoke(this, usb, f, 4 /* RECEIVER_NOT_EXPORTED */); }
            catch (Exception e) { registerReceiver(usb, f); }
        } else registerReceiver(usb, f);
        render();
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(usb); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction())) detect();
    }

    @Override protected void onResume() {
        super.onResume();
        detect();
        if (Conn.get() == null && !triedWifi) { triedWifi = true; resumeWifi(); }
        render();
    }

    /** 上次的 Wi-Fi 会话还有效就直接用（传书服务开着期间会话不变）。 */
    private void resumeWifi() {
        final KindleApi api = Conn.lastWifi(this);
        if (api == null || !api.loggedIn()) return;
        api.connectTimeout = 2500;
        Ui.bg(this, null, new Ui.Job<Map<String, Object>>() {
            @Override Map<String, Object> run() throws Exception { return api.state(); }
            @Override void ok(Map<String, Object> st) {
                if (Conn.get() != null) return;
                api.connectTimeout = 5000;
                WifiStore w = new WifiStore(api);
                w.model = Json.str(st, "name", "");
                Conn.set(w);
                freeBytes = Json.num(st, "free", -1);
                render();
            }
            @Override void fail(Activity a, Exception e) { }
        });
    }

    /** 看看有没有插着 Kindle。 */
    private void detect() {
        Store cur = Conn.get();
        if (cur != null && cur.cable()) {
            if (cur instanceof SafStore && !((SafStore) cur).alive()) Conn.set(null);
            else return;
        }
        UsbDevice d = Conn.findKindle(this);
        if (d == null) {
            Conn.usbKind = UsbKind.NONE;
            Conn.usbNote = Conn.anyUsb(this) ? "插着的 USB 设备不像是 Kindle。" : "";
            // U 盘模式下有些手机不报告 USB 设备，只挂载存储：以前选过的文件夹还能访问就直接用
            tryTree(Conn.savedTree(this), false);
            render();
            return;
        }
        Conn.usbModel = Build.VERSION.SDK_INT >= 21 && d.getProductName() != null ? d.getProductName() : "Kindle";
        int k = Conn.kind(d);
        Conn.usbKind = k;
        if (k == UsbKind.MTP) {
            if (Conn.hasPermission(this, d)) openMtp(d);
            else if (!asking) {
                asking = true;
                Conn.usbNote = "发现 Kindle（MTP）。请在弹出的窗口里点“允许”。";
                Conn.askPermission(this, d);
            }
        } else if (k == UsbKind.MASS) {
            Uri t = Conn.savedTree(this);
            if (t != null) tryTree(t, true);
            else Conn.usbNote = "发现 Kindle（U 盘模式）。点下面的“选择 Kindle 文件夹”，在弹出的窗口里选中 Kindle，再点“使用此文件夹”。";
        }
        render();
    }

    private boolean opening;

    private void openMtp(final UsbDevice d) {
        if (opening) return;
        opening = true;
        Conn.usbNote = "正在连接 Kindle…";
        render();
        Ui.bg(this, null, new Ui.Job<MtpStore>() {
            @Override MtpStore run() throws Exception {
                MtpStore s = MtpStore.open(MainActivity.this, d);
                freeBytes = s.free();
                return s;
            }
            @Override void ok(MtpStore s) { opening = false; Conn.set(s); Conn.usbModel = s.model(); Conn.usbNote = ""; render(); }
            @Override void fail(Activity a, Exception e) { opening = false; Conn.usbNote = Ui.msg(e); render(); }
        });
    }

    private void tryTree(final Uri t, final boolean report) {
        if (t == null) return;
        Ui.bg(this, null, new Ui.Job<SafStore>() {
            @Override SafStore run() throws Exception {
                SafStore s = SafStore.open(MainActivity.this, t);
                freeBytes = s.free();
                return s;
            }
            @Override void ok(SafStore s) { if (Conn.get() == null || !Conn.get().cable()) { Conn.set(s); Conn.usbNote = ""; render(); } }
            @Override void fail(Activity a, Exception e) {
                if (report) { Conn.usbNote = "Kindle 是 U 盘模式，但上次选的文件夹现在打不开。点“选择 Kindle 文件夹”重新选一次。"; render(); }
            }
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == Conn.REQ_TREE && res == RESULT_OK && data != null && data.getData() != null) {
            final Uri u = data.getData();
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception ignored) { }
            Ui.bg(this, "正在打开 Kindle…", new Ui.Job<SafStore>() {
                @Override SafStore run() throws Exception {
                    SafStore s = SafStore.open(MainActivity.this, u);
                    freeBytes = s.free();
                    return s;
                }
                @Override void ok(SafStore s) { Conn.saveTree(MainActivity.this, u); Conn.set(s); Conn.usbNote = ""; render(); }
                @Override void fail(Activity a, Exception e) { Ui.alert(a, "这个文件夹不对", Ui.msg(e)); }
            });
        }
    }

    private void render() {
        LinearLayout body = Ui.page(this, "VeraDroid 管家", false);
        Store s = Conn.get();
        LinearLayout card = Ui.card(body);
        if (s != null) {
            TextView t = Ui.text(this, "已连接 Kindle", 20, Ui.OK);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.addView(t);
            card.addView(Ui.text(this, s.label(), 16, Ui.INK));
            if (freeBytes >= 0) card.addView(Ui.text(this, "剩余空间：" + Ui.size(freeBytes), 16, Ui.INK));
            if (s.cable()) card.addView(Ui.text(this, "用完后拔线即可。数据线连着时 Kindle 不能看书。", 14, Ui.SUB));
            else card.addView(Ui.text(this, "Kindle 上的传书服务一段时间没人用会自动关闭，关了以后重新打开、重新连接即可。", 14, Ui.SUB));
            LinearLayout r = Ui.row(card);
            Ui.small(r, "断开", new View.OnClickListener() { @Override public void onClick(View v) {
                Store cur = Conn.get();
                if (cur instanceof WifiStore) Conn.prefs(MainActivity.this).edit().remove("sid").apply();
                Conn.set(null); freeBytes = -1; render();
            } });
            Ui.small(r, "刷新", new View.OnClickListener() { @Override public void onClick(View v) { refreshFree(); } });
        } else {
            TextView t = Ui.text(this, "还没连接 Kindle", 20, Ui.INK);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.addView(t);
            String note = Conn.usbNote;
            card.addView(Ui.text(this, note.length() > 0 ? note : "两种连法任选一种：\n· 数据线：用 OTG 线把 Kindle 插到手机上，会自动识别。\n· Wi-Fi：Kindle 上已经装了 VeraDroid 时，在 Kindle 的 设置 › 传书 打开服务，然后点下面的“用 Wi-Fi 连接”。", 15, note.length() > 0 ? Ui.WARN : Ui.SUB));
            LinearLayout r = Ui.row(card);
            Ui.small(r, "重新识别数据线", new View.OnClickListener() { @Override public void onClick(View v) { asking = false; detect(); } });
            if (Conn.usbKind == UsbKind.MASS || Conn.usbKind == UsbKind.NONE)
                Ui.small(r, "选择 Kindle 文件夹", new View.OnClickListener() { @Override public void onClick(View v) { Conn.pickTree(MainActivity.this); } });
            Ui.primary(body, "用 Wi-Fi 连接", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, WifiActivity.class)); } });
        }

        if (JailbreakActivity.pending(this)) {
            LinearLayout k = Ui.card(body);
            k.addView(Ui.text(this, "越狱向导做到一半", 17, Ui.WARN));
            k.addView(Ui.text(this, "Kindle 已经准备好了。在 Kindle 上操作完、插回数据线后，点下面继续检查结果。", 15, Ui.SUB));
            Ui.primary(body, "继续越狱向导", go(JailbreakActivity.class));
        } else if (s != null && s.cable()) {
            nextStep(body, s);
        }

        Ui.header(body, "开始");
        Ui.tiles(body,
            "安装 / 更新", "选机型，自动把 VeraDroid 安装脚本放进 Kindle（数据线）", go(InstallActivity.class),
            "一键越狱", "新 Kindle 先越狱才能装 VeraDroid（数据线）", go(JailbreakActivity.class),
            "体检", "空间、固件、版本、升级包、占位文件", go(HealthActivity.class));
        Ui.header(body, "书与阅读");
        Ui.tiles(body,
            "传书", "手机里的书放进 Kindle，看、删 Kindle 上的书", go(BooksActivity.class),
            "阅读进度", "每本书读到哪，拉到手机接着读", go(ProgressActivity.class),
            "手机上读书", "手机书架，读完可同步回 Kindle", go(ShelfActivity.class),
            "书籍工具", "TXT 乱码修复、重复书、书库排序批量删", go(BookToolsActivity.class),
            "笔记导出", "标注整理成 Markdown，分享或存到手机", go(NotesActivity.class),
            "词典", "添加 StarDict 词典给 VeraDroid 阅读器", go(DictActivity.class));
        Ui.header(body, "个性化");
        Ui.tiles(body,
            "屏保", "用相册照片做 Kindle 屏保", go(SaverActivity.class),
            "字体", "给 VeraDroid 或 Kindle 原生阅读器加字体", go(FontsActivity.class),
            "装应用", "把手机里的 APK 装到 Kindle 的 VeraDroid", go(AppsActivity.class));
        Ui.header(body, "维护");
        Ui.tiles(body,
            "备份与恢复", "书、标注、进度、设置等打包存到手机", go(BackupActivity.class),
            "Kindle 管理", "截屏、应用、亮度、重启、日志（Wi-Fi）", go(AdminActivity.class),
            "使用帮助", "数据线怎么插、连不上怎么办", new View.OnClickListener() { @Override public void onClick(View v) { help(); } });
    }

    /** 数据线连着时的主按钮：装了 VeraDroid → 更新；看得出越狱过 → 第一次安装；看不出 → 先越狱 */
    private void nextStep(LinearLayout body, final Store s) {
        if (!(s instanceof RootAccess)) return;
        if (kstateFor != s) {
            kstate = null;
            if (!kscanning) {
                kscanning = true;
                Ui.bg(this, null, new Ui.Job<Jailbreak.State>() {
                    @Override Jailbreak.State run() throws Exception {
                        RootAccess ra = (RootAccess) s;
                        Jailbreak.State st = Jailbreak.detect(ra.hasRoot() ? ra.listRoot() : null, ra.listDocs());
                        if (!st.veradroid) for (Store.Item it : s.list()) if (it.name.matches("(?i)VeraDroid.*-(stop|Launch)\\.sh")) st.veradroid = true;
                        return st;
                    }
                    @Override void ok(Jailbreak.State st) { kscanning = false; kstate = st; kstateFor = s; render(); }
                    @Override void fail(Activity a, Exception e) { kscanning = false; kstateFor = s; }
                });
            }
            return;
        }
        if (kstate == null) return;
        LinearLayout k = Ui.card(body);
        if (kstate.veradroid) {
            k.addView(Ui.text(this, "这台 Kindle 已经装了 VeraDroid", 17, Ui.OK));
            Ui.primary(body, "更新 VeraDroid", go(InstallActivity.class));
        } else if (kstate.jailbroken()) {
            k.addView(Ui.text(this, "下一步：第一次安装 VeraDroid", 17, Ui.INK));
            k.addView(Ui.text(this, "还没装 VeraDroid，看起来已经越狱（发现 " + kstate.signs.get(0).path() + "）。", 15, Ui.SUB));
            Ui.primary(body, "安装 VeraDroid", go(InstallActivity.class));
        } else {
            k.addView(Ui.text(this, "下一步：先越狱，再安装 VeraDroid", 17, Ui.INK));
            k.addView(Ui.text(this, "还没装 VeraDroid，USB 里也看不出越狱的痕迹。没越狱的话先点“一键越狱”；已经越狱过的直接装。", 15, Ui.SUB));
            Ui.primary(body, "一键越狱", go(JailbreakActivity.class));
            LinearLayout r = Ui.row(body);
            Ui.small(r, "已经越狱了，直接安装", go(InstallActivity.class));
        }
    }

    private View.OnClickListener go(final Class<?> c) {
        return new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, c)); } };
    }

    private void refreshFree() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在刷新…", new Ui.Job<Long>() {
            @Override Long run() throws Exception { return s.free(); }
            @Override void ok(Long f) { freeBytes = f; render(); }
        });
    }

    private void help() {
        Ui.alert(this, "使用帮助",
            "【数据线连接】\n"
            + "1. 需要一根 OTG 线（或 USB-C 对 USB-C / USB-C 对 Micro-USB 的线），手机一头插手机，另一头插 Kindle。\n"
            + "2. Kindle 必须停在原生的 Kindle 书库界面：如果正在用 VeraDroid，先从屏幕顶部下滑，点“回到原生 Kindle”，再插线。\n"
            + "3. 新款 Kindle（PW5、PW6、KT5、KT6、Scribe、Colorsoft 等）走 MTP，手机会弹窗问要不要允许，点“允许”。\n"
            + "4. 老款 Kindle（PW2–PW4、Voyage、Oasis、KT4 等）走 U 盘模式：点“选择 Kindle 文件夹”，选中 Kindle（能看到 documents 文件夹的那一层），点“使用此文件夹”。\n"
            + "5. 有的手机要在设置里打开“OTG”开关才能识别外接设备。\n\n"
            + "【Wi-Fi 连接】\n"
            + "Kindle 已经装好 VeraDroid 时可用：在 Kindle 上打开 设置 › 传书，屏幕会显示地址和 4 位 PIN；手机连同一个 Wi-Fi，点“用 Wi-Fi 连接”，可以自动搜索。\n\n"
            + "【不支持】\n"
            + "iPhone / iPad 不支持（这是安卓应用）。Wi-Fi 不能放安装脚本（Kindle 出于安全不收 .sh），安装 / 更新请用数据线。");
    }
}
