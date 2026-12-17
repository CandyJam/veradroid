package com.veradroid.manager;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.veradroid.manager.core.KindleApi;

/**
 * 内嵌 Kindle 自己的管理网页（http://IP:8080/），保证“网页能做的这里都能做”。
 * 会话 Cookie（vdt，HttpOnly）由我们登录时拿到，这里写进 WebView 的 Cookie，不用再输一次 PIN。
 */
public class WebActivity extends Activity {
    private static final int REQ_FILE = 31;
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private String base;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store s = Conn.get();
        if (!(s instanceof WifiStore)) { Ui.toast(this, "请先用 Wi-Fi 连接 Kindle"); finish(); return; }
        KindleApi api = ((WifiStore) s).api;
        base = api.base();
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setCookie(base, "vdt=" + api.session() + "; Path=/");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return outside(url); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return outside(r.getUrl().toString()); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), REQ_FILE); } catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                // Kindle 的文件下载 / 截屏：用系统下载器带上会话 Cookie 下载到“下载”文件夹
                try {
                    DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                    r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url));
                    String name = android.webkit.URLUtil.guessFileName(url, cd, mime);
                    r.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name);
                    r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                    Ui.toast(WebActivity.this, "开始下载：" + name);
                } catch (Exception e) {
                    Ui.toast(WebActivity.this, "下载不了：" + Ui.msg(e));
                }
            }
        });
        setContentView(web);
        web.loadUrl(base + "/");
    }

    /** 只在 Kindle 的地址里浏览；别的链接交给系统浏览器。 */
    private boolean outside(String url) {
        if (url.startsWith(base + "/") || url.equals(base)) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
        return true;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK && web != null && web.canGoBack()) { web.goBack(); return true; }
        return super.onKeyDown(code, e);
    }

    @Override protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
