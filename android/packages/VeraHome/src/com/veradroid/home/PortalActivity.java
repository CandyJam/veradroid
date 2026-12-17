package com.veradroid.home;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * 网页认证（校园网 / 酒店 Wi-Fi）。宿主发现 Kindle 连上的 Wi-Fi 要先网页登录（network.sh portal_check），
 * 把登录地址写到 ctl/portal.url 并发 act.portal；这里先问一句，用户点“去登录”再全屏打开网页。
 * 流量经 slirp 从 Kindle 出去，网页上登录认证的就是这台 Kindle。点“完成”让宿主马上再查一次网络。
 * 网页里不开任何 JS 接口，只是一个普通的浏览页面。
 */
public class PortalActivity extends Activity {
    private WebView web;

    static String url() {
        File f = new File(HostLink.CTL + "portal.url");
        if (!f.isFile() || f.length() > 4096) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String u = r.readLine();
            if (u == null) return null;
            u = u.trim();
            return u.startsWith("http://") || u.startsWith("https://") ? u : null;
        } catch (Throwable t) { return null; }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (url() == null) { finish(); return; }
        ask();
    }

    private void ask() {
        int p = Blocks.dp(this, 28);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setStroke(Math.max(2, Blocks.dp(this, 2)), Color.BLACK);
        bg.setCornerRadius(Blocks.dp(this, 12));
        box.setBackground(bg);
        box.setPadding(p, p, p, p);
        TextView t = new TextView(this);
        t.setText(L.t("这个 Wi-Fi 要先登录"));
        t.setTextColor(Color.BLACK);
        t.setTextSize(24);
        box.addView(t);
        TextView m = new TextView(this);
        m.setText(L.t("Kindle 已经连上，但要先在网页上登录才能上网（校园网、酒店常见）。"));
        m.setTextColor(Color.BLACK);
        m.setTextSize(17);
        m.setPadding(0, Blocks.dp(this, 12), 0, Blocks.dp(this, 24));
        box.addView(m);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        View later = Blocks.button(this, "以后再说", false, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        View go = Blocks.button(this, "去登录", true, new View.OnClickListener() {
            @Override public void onClick(View v) { open(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Blocks.dp(this, 12);
        row.addView(later);
        row.addView(go, lp);
        box.addView(row);
        android.widget.FrameLayout scrim = new android.widget.FrameLayout(this);
        int w = Math.min(getResources().getDisplayMetrics().widthPixels - Blocks.dp(this, 48), Blocks.dp(this, 560));
        scrim.addView(box, new android.widget.FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(scrim);
    }

    private void open() {
        String u = url();
        if (u == null) { VeraToast.show(this, "已经能上网了，不用再登录"); finish(); return; }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int p = Blocks.dp(this, 16);
        bar.setPadding(p, Blocks.dp(this, 10), p, Blocks.dp(this, 10));
        TextView t = new TextView(this);
        t.setText(L.t("Wi-Fi 登录"));
        t.setTextColor(Color.BLACK);
        t.setTextSize(20);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(Blocks.button(this, "完成", true, new View.OnClickListener() {
            @Override public void onClick(View v) { done(); }
        }));
        root.addView(bar);
        View line = new View(this);
        line.setBackgroundColor(Color.BLACK);
        root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Blocks.dp(this, 1))));
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);          // 认证页大多要 JS 提交表单
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.setBackgroundColor(Color.WHITE);
        web.setWebViewClient(new WebViewClient() {   // 跳转留在这个页面里，不去找系统浏览器（系统里没有）
            @Override public void onPageFinished(WebView v, String url) {
                // 墨水屏：页面画完再整屏刷一次，免得停在白屏或留残影
                v.postDelayed(new Runnable() { @Override public void run() { HostLink.cmd("clear"); } }, 600);
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        web.loadUrl(u);
    }

    private void done() {
        HostLink.cmd("netcheck");
        VeraToast.show(this, "好了，正在重新检查网络");
        finish();
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (web != null) { try { web.destroy(); } catch (Throwable ignored) { } web = null; }
        super.onDestroy();
    }
}
