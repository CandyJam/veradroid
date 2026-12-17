// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Send-to-Kindle inbox: shows the device email and pulls pending files to Books/. */
public class InboxActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status;
    private LinearLayout list;
    private View syncBtn;
    private volatile boolean syncing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.WHITE));
        getWindow().setWindowAnimations(0);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.WHITE);
        page.setPadding(dp(16), dp(8), dp(16), dp(8));
        setContentView(page);

        TextView title = Ui.text(this, "邮箱收件", 30, true);
        title.setPadding(0, dp(8), 0, dp(4));
        page.addView(title);

        TextView addr = Ui.text(this, "d-" + Update.deviceId(this) + "@wenjin.jp", 14, false);
        addr.setTextColor(Color.BLACK);
        addr.setPadding(0, 0, 0, dp(4));
        page.addView(addr);

        status = Ui.text(this, "正在检查邮箱…", 15, false);
        status.setPadding(0, dp(4), 0, dp(6));
        page.addView(status);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(6), 0, dp(2));
        actions.addView(Ui.button(this, "返回", 16, false, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        syncBtn = Ui.button(this, "同步", 16, true, new View.OnClickListener() {
            @Override public void onClick(View v) { sync(); }
        });
        actions.addView(syncBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        page.addView(actions);
        Blocks.restyle(this, page, title, actions, "Inbox / mail to Kindle");
        if (Blocks.on(this)) {   // 第十七轮：邮箱地址是这页唯一要记的东西——小标签 + 宋体大字，状态放下面一行小字
            int at = page.indexOfChild(addr);
            TextView lab = Ui.text(this, "把书发到", 13, false);
            Blocks.label(lab);
            lab.setPadding(0, dp(16), 0, dp(4));
            page.addView(lab, at);
            Fonts.title(addr);
            addr.setTextSize(Ui.textSp(24) * Ui.uiScale(this));
            addr.setTextIsSelectable(true);
            addr.setPadding(0, 0, 0, dp(10));
            status.setTextSize(Ui.textSp(14) * Ui.uiScale(this));
            int si = page.indexOfChild(status);
            page.addView(Blocks.hair(this), si);
            status.setPadding(0, dp(12), 0, dp(6));
        } else {   // 第二十轮：经典风格也让地址好认——一行“把书发到”，地址放大、可以选中复制（以前 14 号小字夹在标题下面）
            TextView lab = Ui.text(this, "把书发到", 14, false);
            lab.setPadding(0, dp(12), 0, dp(2));
            page.addView(lab, page.indexOfChild(addr));
            addr.setTextSize(Ui.textSp(20) * Ui.uiScale(this));
            addr.setTextIsSelectable(true);
            addr.setPadding(0, 0, 0, dp(10));
        }

        sync();
    }

    private void sync() {
        if (syncing) return;
        syncing = true;
        if (syncBtn != null) syncBtn.setEnabled(false);
        status.setText(L.t("正在同步到 Books…"));
        new Thread(new Runnable() {
            @Override public void run() {
                InboxSync.sync(InboxActivity.this, new InboxSync.Result() {
                    @Override public void done(final int count, final String error) {
                        if (count > 0) {
                            try { Lib.scan(InboxActivity.this, 0); } catch (Throwable ignored) { }
                        }
                        ui.post(new Runnable() { @Override public void run() {
                            syncing = false;
                            if (isFinishing()) return;
                            if (syncBtn != null) syncBtn.setEnabled(true);
                            if (error != null) { status.setText(L.t("同步失败")); say(error); return; }
                            status.setText(L.t(count > 0 ? "已收 " + count + " 个文件到 Books" : "没有待收文件"));
                            VeraToast.show(InboxActivity.this, count > 0 ? "已放到书架" : "邮箱是空的");
                        }});
                    }
                });
            }
        }, "InboxUI").start();
    }

    private void say(String s) { VeraToast.show(this, s); }
    private int dp(int v) { return Ui.dp(this, v); }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        StatusBarService.suppress(this, false);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        StatusBarService.suppress(this, StatusBarService.hideOnSubPage(this));
        StatusBarService.refresh(this);
    }

    @Override protected void onPause() {
        StatusBarService.suppress(this, false);
        StatusBarService.refresh(this);
        super.onPause();
    }
}
