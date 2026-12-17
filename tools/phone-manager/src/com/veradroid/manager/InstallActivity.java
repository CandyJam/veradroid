package com.veradroid.manager;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.Installer;
import com.veradroid.manager.core.UsbKind;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 一键安装 / 更新：选机型和版本 → 从官网下安装包 → 取出脚本经数据线放进 documents → 图文告诉用户在 Kindle 上点哪个。 */
public class InstallActivity extends Activity {
    private int model = -1;
    private Installer.Edition edition = Installer.Edition.FULL;
    private Installer.Action action = Installer.Action.INSTALL;
    private final java.util.Map<String, String> versions = new java.util.HashMap<String, String>();
    private Boolean hasFull;   // documents 里有没有完整版的脚本（装过的迹象）
    private String fetchedKey;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        model = Installer.suggest(Conn.usbKind != UsbKind.MASS && !(Conn.get() instanceof SafStore), Conn.usbModel);
        if (Conn.usbKind == UsbKind.NONE && Conn.get() == null) model = -1;
        checkInstalled();
        render();
    }

    private void checkInstalled() {
        final Store s = Conn.get();
        if (s == null || !s.cable()) return;
        Ui.bg(this, null, new Ui.Job<Boolean>() {
            @Override Boolean run() throws Exception {
                for (String n : new String[] { "VeraDroid.sh", "VeraDroid-Experimental.sh", "VeraDroid-Legacy.sh", "VeraDroid-Update.sh", "VeraDroid-stop.sh" })
                    if (s.exists(n)) return true;
                return false;
            }
            @Override void ok(Boolean has) { hasFull = has; if (has && edition == Installer.Edition.FULL) action = Installer.Action.UPDATE; render(); }
            @Override void fail(Activity a, Exception e) { }
        });
    }

    private void fetchLatest() {
        if (model < 0) return;
        final Installer.Plan p = Installer.plan(Installer.MODELS.get(model), edition, action);
        final String key = p.versionUrl;
        if (key.equals(fetchedKey)) return;
        fetchedKey = key;
        Ui.bg(this, null, new Ui.Job<String>() {
            @Override String run() throws Exception { return Installer.versionOf(new String(download(p.versionUrl, 65536), "UTF-8"), p.versionField); }
            @Override void ok(String v) {
                versions.put(key, v);
                if (model >= 0 && Installer.plan(Installer.MODELS.get(model), edition, action).versionUrl.equals(key)) render();
            }
            @Override void fail(Activity a, Exception e) { fetchedKey = null; }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "一键安装 / 更新", true);
        Store s = Conn.get();
        if (s == null || !s.cable()) {
            LinearLayout w = Ui.card(body);
            w.addView(Ui.text(this, s == null ? "请先用数据线把 Kindle 连到手机" : "现在是 Wi-Fi 连接，安装要用数据线",
                17, Ui.WARN));
            w.addView(Ui.text(this, "安装脚本只能经数据线放进 Kindle（Kindle 的 Wi-Fi 传书出于安全不收脚本）。可以先选好下面的选项，插上线回到首页连上后再来。\n已经装好 VeraDroid 的话，也可以直接在 Kindle 上 设置 › 检查更新。", 15, Ui.SUB));
        }

        Ui.header(body, "第 1 步：你的 Kindle 是哪一款？");
        Ui.para(body, "在 Kindle 的 设置 › 设备选项 › 设备信息 里能看到型号。").setTextColor(Ui.SUB);
        for (int i = 0; i < Installer.MODELS.size(); i++) {
            final int idx = i;
            Installer.Model m = Installer.MODELS.get(i);
            LinearLayout k = Ui.bigButton(body, m.name + (i == model ? "（已选）" : ""), m.hint + (m.mtp ? "" : " · 数据线为 U 盘模式"),
                new View.OnClickListener() { @Override public void onClick(View v) { model = idx; render(); fetchLatest(); } });
            if (i == model) k.setBackground(Ui.round(0xFFE8EEF5, Ui.dp(this, 12), Ui.ACCENT));
        }
        if (model < 0) return;

        Ui.header(body, "第 2 步：装哪个版本？");
        choice(body, edition == Installer.Edition.FULL, "完整版", "安卓桌面 + 软件商店，能装各种阅读应用", new Runnable() { @Override public void run() { edition = Installer.Edition.FULL; render(); fetchLatest(); } });
        choice(body, edition == Installer.Edition.MINI, "Mini 极简版", "只为微信读书，更省内存、更快；可以和完整版并存", new Runnable() { @Override public void run() { edition = Installer.Edition.MINI; render(); fetchLatest(); } });

        if (edition == Installer.Edition.FULL) {
            Ui.header(body, "第 3 步：第一次装，还是更新？");
            choice(body, action == Installer.Action.INSTALL, "第一次安装", "Kindle 上还没有 VeraDroid", new Runnable() { @Override public void run() { action = Installer.Action.INSTALL; render(); } });
            choice(body, action == Installer.Action.UPDATE, "更新已装的完整版", "保留书、应用和设置，原地升级", new Runnable() { @Override public void run() { action = Installer.Action.UPDATE; render(); } });
            if (Boolean.TRUE.equals(hasFull)) Ui.para(body, "检测到 Kindle 上已经有 VeraDroid 的脚本，一般选“更新”。").setTextColor(Ui.SUB);
        } else {
            Ui.para(body, "Mini 的安装脚本也负责更新：已经装过 Mini 的，再运行一次就是原地更新，微信读书登录和书库都保留。").setTextColor(Ui.SUB);
        }

        final Installer.Plan p = Installer.plan(Installer.MODELS.get(model), edition, action);
        String latest = versions.containsKey(p.versionUrl) ? versions.get(p.versionUrl) : "";
        LinearLayout sum = Ui.card(body);
        sum.addView(Ui.text(this, "将要放进 Kindle 的文件", 15, Ui.SUB));
        TextView t = Ui.text(this, "documents / " + p.script, 18, Ui.INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        sum.addView(t);
        sum.addView(Ui.text(this, p.editionName() + (latest.isEmpty() ? "" : " · 官网最新 " + latest), 15, Ui.INK));
        sum.addView(Ui.text(this, "需要：Kindle 已越狱、剩余空间至少 1 GB（Mini 1.5 GB）、电量 30% 以上；在线安装时 Kindle 要能连 Wi-Fi。", 14, Ui.SUB));
        LinearLayout jr = Ui.row(sum);
        Ui.small(jr, "还没越狱？一键越狱", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new android.content.Intent(InstallActivity.this, JailbreakActivity.class)); } });
        if (!versions.containsKey(p.versionUrl)) fetchLatest();
        Ui.primary(body, "下载并放进 Kindle", new View.OnClickListener() { @Override public void onClick(View v) { start(p); } });
    }

    private void choice(LinearLayout body, boolean on, String title, String sub, final Runnable r) {
        LinearLayout k = Ui.bigButton(body, title + (on ? "（已选）" : ""), sub, new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        if (on) k.setBackground(Ui.round(0xFFE8EEF5, Ui.dp(this, 12), Ui.ACCENT));
    }

    private void start(final Installer.Plan p) {
        final Store s = Conn.get();
        if (s == null || !s.cable()) {
            Ui.alert(this, "要用数据线", "请用数据线把 Kindle 连到手机（Kindle 停在原生书库界面），回首页看到“已连接 Kindle”后再点这里。");
            return;
        }
        boolean isMtp = s instanceof MtpStore;
        if (isMtp != p.model.mtp) {
            Ui.confirm(this, "机型和数据线对不上",
                "你选的“" + p.model.name + "”数据线应该是" + (p.model.mtp ? " MTP" : " U 盘模式") + "，但现在连的是" + (isMtp ? " MTP" : " U 盘模式") + "。\n装错了脚本会安装失败。确定机型没选错吗？",
                "没选错，继续", new Runnable() { @Override public void run() { InstallActivity.this.run(p, s); } });
            return;
        }
        run(p, s);
    }

    private void run(final Installer.Plan p, final Store s) {
        Ui.bg(this, "正在从官网下载安装包…", new Ui.Job<String>() {
            @Override String run() throws Exception {
                byte[] zip = download(p.zipUrl, 8 * 1024 * 1024);
                byte[] sh = Installer.extract(new ByteArrayInputStream(zip), p.script);
                if (sh == null) throw new IOException("安装包里没有 " + p.script + "，官网可能刚改版。请到官网 veradroid.wenjin.jp 按教程手动安装。");
                if (!Installer.looksLikeScript(sh)) throw new IOException("下载的内容不对（不是安装脚本），请稍后再试。");
                say("正在放进 Kindle…");
                s.put(p.script, new ByteArrayInputStream(sh), sh.length, true, null);
                if (!s.exists(p.script)) throw new IOException("放进 Kindle 后没找到文件，请重试");
                return Installer.shelfName(sh, p.script);
            }
            @Override void ok(String shelf) { done(p, shelf); }
        });
    }

    static byte[] download(String url, int max) throws IOException {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "VeraDroid-Manager/1.0 (Android)");
            c.setInstanceFollowRedirects(false);
            try {
                int code = c.getResponseCode();
                if (code / 100 == 3) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null) throw new IOException("官网跳转出错");
                    URL next = new URL(new URL(url), loc);
                    if (!"https".equals(next.getProtocol())) throw new IOException("官网跳转到了不安全的地址，已停止");
                    url = next.toString();
                    continue;
                }
                if (code != 200) throw new IOException("官网暂时下载不了（" + code + "），请稍后再试");
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[65536];
                int k;
                while ((k = in.read(b)) > 0) {
                    bo.write(b, 0, k);
                    if (bo.size() > max) throw new IOException("下载的文件大得不正常");
                }
                in.close();
                return bo.toByteArray();
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("官网跳转次数太多");
    }

    /** 放好以后：图文说明在 Kindle 上点哪个。 */
    private void done(Installer.Plan p, String shelf) {
        LinearLayout body = Ui.page(this, "已放进 Kindle", true);
        LinearLayout k = Ui.card(body);
        TextView ok = Ui.text(this, p.script + " 已放进 Kindle 的 documents", 17, Ui.OK);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        k.addView(ok);
        k.addView(Ui.text(this, "接下来在 Kindle 上操作：", 15, Ui.SUB));

        ShelfHint hint = new ShelfHint(this, shelf);
        body.addView(hint, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 300)));

        boolean upd = p.action == Installer.Action.UPDATE && p.edition == Installer.Edition.FULL;
        step(body, 1, "拔掉数据线", "Kindle 上如果提示“弹出”之类，直接拔线即可。");
        step(body, 2, "Kindle 连上 Wi-Fi", "在线安装" + (upd ? "/更新" : "") + "要从官网下载系统，Kindle 必须联网。");
        step(body, 3, "回到 Kindle 书库，点「" + shelf + "」", "就像打开一本书一样点它（上图里加粗的那一本）。如果书库里没看到，等几秒或下拉刷新；按“最近”排序时它在最前面。");
        if (p.edition == Installer.Edition.MINI)
            step(body, 4, "等它自己装完", "会自动识别机型、装系统、下载微信读书，装好后书库里多一个「VeraDroid Mini」，以后点它进入。");
        else if (upd)
            step(body, 4, "等它自己更新完", "几分钟后自动重启进入 VeraDroid，书、应用和设置都会保留。");
        else
            step(body, 4, "等约 2–3 分钟", "装完会自动进入 VeraDroid 桌面。以后在书库点「VeraDroid」进入。");
        if (Installer.TIER_LEGACY.equals(p.model.tier) && p.edition == Installer.Edition.FULL)
            Ui.para(body, "老机型提示：如果书库里看不到 .sh 脚本（老的 KUAL 越狱），请到官网“老机型安装页”下载 KUAL 扩展放进 extensions/，在 KUAL 里点安装。").setTextColor(Ui.SUB);
        Ui.para(body, "装的过程中不要插数据线，也不要关机。遇到问题可以到官网 veradroid.wenjin.jp 看安装教程。").setTextColor(Ui.SUB);
        Ui.primary(body, "完成", new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
    }

    private void step(LinearLayout body, int n, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView num = Ui.text(this, String.valueOf(n), 20, Color.WHITE);
        num.setGravity(android.view.Gravity.CENTER);
        num.setBackground(Ui.round(Ui.ACCENT, Ui.dp(this, 18), 0));
        row.addView(num, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 12), 0, 0, 0);
        TextView t = Ui.text(this, title, 17, Ui.INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);
        col.addView(Ui.text(this, sub, 14, Ui.SUB));
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        body.addView(row);
    }

    /** 画一台 Kindle，书库里一格书，其中一本是脚本（加粗、带手指）。 */
    static final class ShelfHint extends View {
        private final String name;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);

        ShelfHint(Context c, String name) { super(c); this.name = name; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            float kh = h - 8 * d, kw = kh * 0.72f, x0 = (w - kw) / 2, y0 = 4 * d;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF2A2A2A);
            c.drawRoundRect(new RectF(x0, y0, x0 + kw, y0 + kh), 14 * d, 14 * d, p);
            float m = 12 * d;
            RectF scr = new RectF(x0 + m, y0 + m, x0 + kw - m, y0 + kh - m * 1.6f);
            p.setColor(0xFFF2F0EA);
            c.drawRect(scr, p);
            tp.setColor(0xFF333333);
            tp.setTextSize(11 * d);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("书库", scr.left + 8 * d, scr.top + 16 * d, tp);
            int cols = 3, rows = 2;
            float gx = 8 * d, top = scr.top + 26 * d;
            float cw = (scr.width() - gx * (cols + 1)) / cols, ch = (scr.bottom - top - gx * (rows + 1)) / rows;
            for (int r = 0; r < rows; r++) for (int col = 0; col < cols; col++) {
                float x = scr.left + gx + col * (cw + gx), y = top + gx + r * (ch + gx);
                boolean hit = r == 0 && col == 0;
                p.setStyle(Paint.Style.FILL);
                p.setColor(hit ? 0xFFFFFFFF : 0xFFD9D6CE);
                c.drawRect(x, y, x + cw, y + ch, p);
                if (hit) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * d);
                    p.setColor(Ui.ACCENT);
                    c.drawRect(x, y, x + cw, y + ch, p);
                    tp.setTextSize(10 * d);
                    tp.setColor(0xFF111111);
                    android.text.StaticLayout sl = new android.text.StaticLayout(TextUtils.ellipsize(name, tp, (cw - 8 * d) * 3, TextUtils.TruncateAt.END),
                        tp, (int) (cw - 8 * d), android.text.Layout.Alignment.ALIGN_CENTER, 1f, 0f, false);
                    c.save();
                    c.translate(x + 4 * d, y + 8 * d);
                    sl.draw(c);
                    c.restore();
                    // 手指 / 箭头
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFE65100);
                    float ax = x + cw * 0.7f, ay = y + ch * 0.75f;
                    Path arrow = new Path();
                    arrow.moveTo(ax, ay);
                    arrow.lineTo(ax + 18 * d, ay + 8 * d);
                    arrow.lineTo(ax + 10 * d, ay + 11 * d);
                    arrow.lineTo(ax + 16 * d, ay + 22 * d);
                    arrow.lineTo(ax + 11 * d, ay + 24 * d);
                    arrow.lineTo(ax + 6 * d, ay + 13 * d);
                    arrow.lineTo(ax, ay + 19 * d);
                    arrow.close();
                    c.drawPath(arrow, p);
                } else {
                    p.setColor(0xFFBBB7AD);
                    p.setStyle(Paint.Style.FILL);
                    c.drawRect(x + cw * 0.15f, y + ch * 0.2f, x + cw * 0.85f, y + ch * 0.26f, p);
                    c.drawRect(x + cw * 0.15f, y + ch * 0.32f, x + cw * 0.6f, y + ch * 0.38f, p);
                }
            }
        }
    }
}
