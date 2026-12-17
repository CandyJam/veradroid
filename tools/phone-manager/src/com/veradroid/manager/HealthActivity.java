package com.veradroid.manager;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.veradroid.manager.core.Health;
import com.veradroid.manager.core.Installer;
import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KPaths;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 体检：剩余空间、固件、型号、VeraDroid 版本对比官网、升级包 / 越狱占位文件残留（一键删）、空间占用分类。 */
public class HealthActivity extends Activity {
    private List<Health.Check> checks;
    private Health.Check space;
    private String spaceNote = "";
    private boolean spaceRunning;
    private String extra = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render();
        run();
    }

    private void run() {
        final Store s = Conn.get();
        if (s == null) return;
        Ui.bg(this, "正在体检…", new Ui.Job<List<Health.Check>>() {
            @Override List<Health.Check> run() throws Exception {
                Health.Input in = new Health.Input();
                extra = "";
                if (s instanceof Fs) {
                    Fs fs = (Fs) s;
                    in.free = s.free();
                    if (fs.fullRoot()) {
                        in.root = fs.ls("");
                        in.installed = FsUtil.readText(fs, KPaths.VD_VERSION);
                        in.model = FsUtil.readText(fs, KPaths.VD_MODEL);
                        in.firmware = FsUtil.readText(fs, KPaths.FW);
                        if (in.root != null) for (KFile f : in.root) if (f.folder && f.name.equalsIgnoreCase(KPaths.VD_MINI)) in.mini = true;
                        if (in.mini) in.miniVersion = FsUtil.readText(fs, KPaths.MINI_VERSION);
                        if (in.root != null) for (KFile f : in.root) if (f.folder && f.name.equalsIgnoreCase(KPaths.VD)) in.vdFolder = true;
                    } else extra = "你当时只选了 documents 文件夹，看不到 Kindle 根目录，固件、版本、升级包这几项没法查。想查全的话回首页点“选择 Kindle 文件夹”，选 Kindle 最外面那一层。";
                    if (Health.modelId(in.model) == null) in.model = s instanceof MtpStore ? ((MtpStore) s).model() : Conn.usbModel;
                } else if (s instanceof WifiStore) {
                    Map<String, Object> ov = ((WifiStore) s).api.get("/api/overview");
                    Map<String, Object> h = Json.obj(ov.get("hostinfo"));
                    Map<String, Object> lib = Json.obj(ov.get("kindleLib"));
                    in.model = Json.str(h, "model", "");
                    in.firmware = Json.str(h, "firmware", "");
                    in.installed = Json.str(h, "vdversion", "");
                    in.free = lib != null ? Json.num(lib, "free", -1) : s.free();
                    extra = "Wi-Fi 连接看不到 Kindle 根目录：升级包、越狱占位文件、空间占用这几项要用数据线才能查。";
                }
                boolean full = in.installed != null && !in.installed.trim().isEmpty();
                String fam = full ? Health.family(Health.modelId(in.model)) : in.mini ? Health.MINI : null;
                String url = Health.latestUrl(fam);
                if (url != null) {
                    try { in.latest = Installer.versionOf(new String(InstallActivity.download(url, 65536), "UTF-8"), Health.latestField(fam)); }
                    catch (Exception e) { in.latest = null; }
                    if (in.latest != null && in.latest.isEmpty()) in.latest = null;
                }
                if (full && fam == null) extra = (extra.isEmpty() ? "" : extra + "\n") + "没认出机型（veradroid/model 读不到），所以没法和网站上的最新版比。";
                return Health.run(in);
            }
            @Override void ok(List<Health.Check> r) {
                checks = r;
                render();
                Store cur = Conn.get();
                if (cur instanceof Fs && space == null) runSpace((Fs) cur);
            }
        });
    }

    private void runSpace(final Fs fs) {
        spaceRunning = true;
        render();
        Ui.bg(this, null, new Ui.Job<Health.Check>() {
            long[] t = new long[Health.SPACE.length];
            int count;
            boolean partial;
            final long deadline = System.currentTimeMillis() + 40000;

            void du(String dir) throws IOException {
                List<KFile> ls = fs.ls(dir);
                if (ls == null) return;
                for (KFile f : ls) {
                    if (++count > 60000 || System.currentTimeMillis() > deadline) { partial = true; return; }
                    if (f.folder) du(f.path);
                    else t[Health.spaceCat(f.path)] += Math.max(0, f.size);
                }
            }

            @Override Health.Check run() throws Exception {
                du(fs.fullRoot() ? "" : KPaths.DOCS);
                return Health.spaceCheck(t, partial);
            }
            @Override void ok(Health.Check c) {
                spaceRunning = false;
                space = c;
                spaceNote = partial ? "文件太多，只数了一部分（约 " + count + " 个），数字偏小。" : "";
                render();
            }
            @Override void fail(Activity a, Exception e) { spaceRunning = false; spaceNote = "统计失败：" + Ui.msg(e); render(); }
        });
    }

    private void render() {
        LinearLayout body = Ui.page(this, "体检", true);
        Store s = Conn.get();
        if (s == null) { Ui.para(body, "还没连接 Kindle。请回首页用数据线或 Wi-Fi 连接。"); return; }
        Ui.para(body, "连接：" + s.label()).setTextColor(Ui.SUB);
        if (checks == null) return;
        int bad = 0;
        for (Health.Check c : checks) if (!c.ok) bad++;
        if (space != null && !space.ok) bad++;
        LinearLayout sum = Ui.card(body);
        TextView st = Ui.text(this, bad == 0 ? "一切正常" : bad + " 项建议处理", 20, bad == 0 ? Ui.OK : Ui.WARN);
        st.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        sum.addView(st);
        if (!extra.isEmpty()) sum.addView(Ui.text(this, extra, 14, Ui.SUB));

        for (Health.Check c : checks) item(body, c);
        if (s instanceof Fs) {
            if (space != null) item(body, space);
            else if (spaceRunning) {
                LinearLayout k = Ui.card(body);
                k.addView(Ui.text(this, "空间占用", 17, Ui.INK));
                k.addView(Ui.text(this, "正在统计各类文件占了多少空间…（文件多的话要等一会儿）", 14, Ui.SUB));
            }
            if (!spaceNote.isEmpty()) Ui.para(body, spaceNote).setTextColor(Ui.SUB);
        }
        LinearLayout r = Ui.row(body);
        Ui.small(r, "重新体检", new View.OnClickListener() { @Override public void onClick(View v) { space = null; spaceNote = ""; checks = null; render(); run(); } });
    }

    private void item(LinearLayout body, final Health.Check c) {
        LinearLayout k = Ui.card(body);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView t = Ui.text(this, c.title, 17, Ui.INK);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        top.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        top.addView(Ui.text(this, c.verdict(), 15, c.ok ? Ui.OK : Ui.WARN));
        k.addView(top);
        k.addView(Ui.text(this, c.value, 16, Ui.INK));
        k.addView(Ui.text(this, c.note, 14, Ui.SUB));
        if (!c.fix.isEmpty()) {
            LinearLayout r = Ui.row(k);
            Ui.small(r, "一键删掉" + (c.fixBytes > 0 ? "（腾出 " + Ui.size(c.fixBytes) + "）" : ""), new View.OnClickListener() { @Override public void onClick(View v) { fix(c); } });
        }
        if ("ver".equals(c.id) && !c.ok) {
            LinearLayout r = Ui.row(k);
            Ui.small(r, "去更新", new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(HealthActivity.this, InstallActivity.class)); } });
        }
    }

    private void fix(final Health.Check c) {
        final Fs fs = FsUtil.fs();
        if (fs == null) return;
        Ui.confirmFiles(this, "删除这些文件？", "下面是 Kindle 根目录里要删的，删了不能恢复：", c.fix, "删除", new Runnable() {
            @Override public void run() {
                Ui.bg(HealthActivity.this, "正在删除…", new Ui.Job<Void>() {
                    @Override Void run() throws Exception { for (String n : c.fix) fs.remove(n); return null; }
                    @Override void ok(Void v) { Ui.toast(HealthActivity.this, "已删除"); checks = null; space = null; render(); HealthActivity.this.run(); }
                });
            }
        });
    }
}
