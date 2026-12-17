package com.veradroid.manager;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.Discovery;
import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KindleApi;

import java.util.List;
import java.util.Map;

/** Wi-Fi 连接：输入（或自动搜索）Kindle 的地址，再输入 Kindle 屏幕上的 PIN。 */
public class WifiActivity extends Activity {
    private EditText ip, pin;
    private LinearLayout found;
    private TextView scanState;
    private Discovery scanning;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout body = Ui.page(this, "用 Wi-Fi 连接", true);
        Ui.para(body, "1. 在 Kindle 上打开 VeraDroid 的 设置 › 传书，打开服务。\n2. Kindle 屏幕上会显示地址（比如 http://192.168.1.23:8080）和 4 位 PIN。\n3. 手机连同一个 Wi-Fi，在下面填上，或点“自动搜索”。");

        LinearLayout c = Ui.card(body);
        c.addView(Ui.text(this, "Kindle 地址", 15, Ui.SUB));
        ip = new EditText(this);
        ip.setHint("例如 192.168.1.23");
        ip.setTextSize(20);
        ip.setSingleLine(true);
        ip.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        KindleApi last = Conn.lastWifi(this);
        if (last != null) ip.setText(last.port == 8080 ? last.host : last.host + ":" + last.port);
        c.addView(ip);
        c.addView(Ui.text(this, "PIN（Kindle 屏幕上的 4 位数字）", 15, Ui.SUB));
        pin = new EditText(this);
        pin.setHint("····");
        pin.setTextSize(24);
        pin.setSingleLine(true);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER);
        c.addView(pin);
        Ui.primary(body, "连接", new View.OnClickListener() { @Override public void onClick(View v) { connect(); } });

        Ui.header(body, "自动搜索");
        LinearLayout sc = Ui.card(body);
        scanState = Ui.text(this, "在手机所在的 Wi-Fi 里找开着传书服务的 Kindle，大约 10 秒。", 15, Ui.SUB);
        sc.addView(scanState);
        found = new LinearLayout(this);
        found.setOrientation(LinearLayout.VERTICAL);
        sc.addView(found);
        LinearLayout r = Ui.row(sc);
        Ui.small(r, "开始搜索", new View.OnClickListener() { @Override public void onClick(View v) { scan(); } });
    }

    @Override protected void onDestroy() {
        if (scanning != null) scanning.cancel();
        super.onDestroy();
    }

    private void scan() {
        if (scanning != null) return;
        final List<String> mine = Discovery.localIPv4();
        if (mine.isEmpty()) { Ui.alert(this, "没有连 Wi-Fi", "手机好像没连 Wi-Fi。请先连上和 Kindle 相同的 Wi-Fi。"); return; }
        found.removeAllViews();
        scanState.setText("正在搜索 " + mine.get(0) + " 所在的网络…");
        scanning = new Discovery();
        final Discovery d = scanning;
        new Thread(new Runnable() {
            @Override public void run() {
                final int[] n = { 0 };
                d.scan(mine, new Discovery.Listener() {
                    @Override public void found(final String host, final int port) {
                        n[0]++;
                        Ui.MAIN.post(new Runnable() { @Override public void run() { addFound(host, port); } });
                    }
                    @Override public void progress(final int done, final int total) {
                        if (done % 40 == 0) Ui.MAIN.post(new Runnable() { @Override public void run() { scanState.setText("正在搜索… " + (done * 100 / Math.max(1, total)) + "%"); } });
                    }
                });
                Ui.MAIN.post(new Runnable() {
                    @Override public void run() {
                        scanning = null;
                        scanState.setText(n[0] == 0 ? "没找到。请确认 Kindle 上的传书服务开着、Kindle 没有休眠，手机和 Kindle 连的是同一个 Wi-Fi（有的路由器开了“访客隔离”也找不到，这时请手动输入地址）。"
                            : "找到 " + n[0] + " 台，点一下填入地址，再输入 PIN。");
                    }
                });
            }
        }, "scan").start();
    }

    private void addFound(final String host, final int port) {
        final String addr = port == 8080 ? host : host + ":" + port;
        Ui.bigButton(found, "Kindle  " + addr, "点这里填入", new View.OnClickListener() {
            @Override public void onClick(View v) { ip.setText(addr); pin.requestFocus(); }
        });
    }

    private void connect() {
        String a = ip.getText().toString().trim();
        final String p = pin.getText().toString().trim();
        a = a.replaceFirst("^https?://", "");
        int slash = a.indexOf('/');
        if (slash >= 0) a = a.substring(0, slash);
        if (a.isEmpty()) { Ui.toast(this, "请填 Kindle 的地址"); return; }
        if (p.length() < 4) { Ui.toast(this, "请填 Kindle 屏幕上的 4 位 PIN"); return; }
        String host = a;
        int port = -1;
        int colon = a.lastIndexOf(':');
        if (colon > 0 && a.indexOf(':') == colon) {
            host = a.substring(0, colon);
            try { port = Integer.parseInt(a.substring(colon + 1)); } catch (Exception e) { Ui.toast(this, "端口不对"); return; }
        }
        final String fh = host;
        final int fp = port;
        Ui.bg(this, "正在连接 Kindle…", new Ui.Job<KindleApi>() {
            @Override KindleApi run() throws Exception {
                int[] ports = fp > 0 ? new int[] { fp } : KindleApi.PORTS;
                Exception last = null;
                for (int pt : ports) {
                    if (fp <= 0 && pt != 8080 && !KindleApi.probe(fh, pt, 1500)) continue;
                    KindleApi api = new KindleApi(fh, pt);
                    try { api.login(p); return api; }
                    catch (KindleApi.ApiException e) { throw e; }
                    catch (Exception e) { last = e; }
                }
                throw last != null ? last : new Exception("连不上 Kindle");
            }
            @Override void ok(final KindleApi api) {
                Conn.saveWifi(WifiActivity.this, api);
                final WifiStore w = new WifiStore(api);
                Ui.bg(WifiActivity.this, null, new Ui.Job<Map<String, Object>>() {
                    @Override Map<String, Object> run() throws Exception { return api.state(); }
                    @Override void ok(Map<String, Object> st) {
                        w.model = Json.str(st, "name", "");
                        Conn.set(w);
                        if (Json.bool(st, "locked", false)) Ui.toast(WifiActivity.this, "已连接，但 Kindle 上的 VeraDroid 锁屏了：先在 Kindle 上解锁才能操作");
                        else Ui.toast(WifiActivity.this, "已连接 Kindle");
                        finish();
                    }
                    @Override void fail(Activity a, Exception e) { Conn.set(w); finish(); }
                });
            }
        });
    }
}
