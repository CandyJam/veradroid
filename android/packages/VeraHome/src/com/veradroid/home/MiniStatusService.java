package com.veradroid.home;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.Calendar;
import java.util.Map;

/**
 * 阅读时的角落小状态（设置里默认关）：屏幕一个角上两小块——Wi-Fi 图标和电量 %（可选再加时间），不用拉下拉面板就能看到
 * Wi-Fi 开没开、连没连上（下载完章节关掉 Wi-Fi 离线读省电，就看这个图标）。点 Wi-Fi 图标开 / 关 Wi-Fi，走和下拉面板一样的宿主命令（wifi 0|1）。
 *
 * 墨水屏友好：
 *  - 不轮询、不动画。只有广播 / inotify 触发：电池广播（按 5% 一档才重画）、宿主写 ctl/status（Wi-Fi 开关 / 地址）、屏幕亮、前台应用换了时问宿主要一次 status、
 *    显示时间时才多听一个分钟广播。
 *  - 画面签名（MiniLogic.signature）没变就不 invalidate，不会让显示桥白白刷一块。
 *  - 两个很小的窗口：Wi-Fi 图标（接触摸，只有它自己那一块）、电量文字（FLAG_NOT_TOUCHABLE，触摸直接穿到下面的应用）；除此之外不盖任何东西。
 *  - 桌面 / 面板 / 设置等自己的页面在前台时隐藏（和 StatusBarService 用同一套抑止）；锁屏窗口比它们都高，盖在上面。
 *  - 完整的“状态栏”开着时不画（它已经有时间和电量）。
 */
public class MiniStatusService extends Service {
    private static final String TAG = "VeraMiniStatus";
    static final String KEY_ON = "mini_on", KEY_POS = "mini_pos", KEY_CLOCK = "mini_clock";
    /** 小图标外面的细黑框（默认有）、大小（MiniLogic.SIZE_LABELS 的下标，默认“标准”）——#275 */
    static final String KEY_FRAME = "mini_frame", KEY_SIZE = "mini_size";
    private float sc = 1f; private boolean frame = true;
    private int px(int v) { return Math.max(1, Math.round(dp(v) * sc)); }
    private static volatile boolean active;
    private static volatile boolean reserving;

    private WindowManager wm;
    private View reserve;   // 顶部角落模式下的透明 TYPE_STATUS_BAR 占位窗口：让应用顶栏（如微信读书搜索栏）自动下移不重叠
    private View strip;     // 顶部角落模式：占位让出来的那一截整条刷白（不然没人画，显示成一条黑边，#123 / #124）
    private WifiIcon icon;
    private StatusBarService.BtIconView btIcon;
    private InfoView info;
    private boolean shown;
    private String lastSig;
    private int wifiNow = MiniLogic.WIFI_NOLINK;
    private int btNow = MiniLogic.BT_OFF;
    private boolean btSup;
    private int pctNow = -1;
    private boolean chargingNow;
    private boolean receivers;
    private boolean clockReceiver;
    private final Handler handler = new Handler();
    private static long toNextMinute() { return 60000 - System.currentTimeMillis() % 60000 + 300; }
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            redraw();
            if (clockReceiver) handler.postDelayed(this, toNextMinute());
        }
    };
    private void scheduleClockTick() {
        handler.removeCallbacks(clockTick);
        if (clockReceiver) handler.postDelayed(clockTick, toNextMinute());
    }

    /** 设置或抑止变了：按当前设置开 / 关。可以从任何地方多次调用。 */
    static void sync(Context c) { sync(c, false); }

    /** 角落小状态开启且位于屏幕顶部（左上/右上）时，需要释放系统顶部状态栏占位，避免遮挡微信读书右上角搜索栏。 */
    static boolean wantsTopReserve(Context c) {
        if (c == null) return false;
        try {
            android.content.SharedPreferences p = Store.prefs(c, "home");
            return p.getBoolean(KEY_ON, false)
                && !p.getBoolean("statusbar", false)
                && MiniLogic.top(MiniLogic.clampPos(p.getInt(KEY_POS, MiniLogic.TOP_RIGHT)));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean reserving() { return reserving; }

    /** reload = 设置（开关 / 位置 / 时间）变了：整个重搭；否则只是抑止状态变了，已经在跑就只重画一次判断。 */
    static void sync(Context c, boolean reload) {
        boolean want = false, sbOn = false;
        try {
            android.content.SharedPreferences p = Store.prefs(c, "home");
            sbOn = p.getBoolean("statusbar", false);
            want = p.getBoolean(KEY_ON, false) && !sbOn;
        } catch (Throwable ignored) { }
        if (!sbOn) StatusBarService.syncPolicy(c, false);
        if (want) c.startService(new Intent(c, MiniStatusService.class).putExtra("reload", reload));
        else if (active) c.stopService(new Intent(c, MiniStatusService.class));
    }

    /** 前台应用换了（HostService 看到的）：Wi-Fi 的状态宿主不会主动说，问一次。 */
    static void onForeground(Context c) {
        if (active) HostLink.cmd("status");
    }

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                int[] hb = HostLink.hostBattery();
                if (hb != null) {
                    pctNow = hb[0];
                    chargingNow = hb[1] == 1;
                } else {
                    int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (lv >= 0 && sc > 0) pctNow = Math.min(100, lv * 100 / sc);
                    int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    chargingNow = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                }
                redraw();
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                HostLink.cmd("status");
                redraw();
                scheduleClockTick();
            } else {
                redraw();   // 分钟 / 改时间
                scheduleClockTick();
            }
        }
    };

    private final CtlWatch.Listener ctl = new CtlWatch.Listener() {
        @Override public void onCtl(String name) {
            if (!"status".equals(name) && !"batt".equals(name)) return;
            handler.post(new Runnable() { @Override public void run() { readStatus(); redraw(); scheduleClockTick(); } });
        }
    };

    private void readStatus() {
        try {
            Map<String, String> st = HostLink.status(this);
            wifiNow = MiniLogic.wifiState(st.get("wifi"), st.get("lanip"));
            btSup = "1".equals(st.get("btsupported"));
            btNow = MiniLogic.btState(st.get("bton"), st.get("btdev"));
            int[] hb = HostLink.hostBattery();
            if (hb != null) {
                pctNow = hb[0];
                chargingNow = hb[1] == 1;
            }
        } catch (Throwable ignored) { }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        android.content.SharedPreferences p = Store.prefs(this, "home");
        if (!p.getBoolean(KEY_ON, false) || p.getBoolean("statusbar", false)) { teardown(); stopSelf(); return START_NOT_STICKY; }
        boolean reload = i == null || i.getBooleanExtra("reload", false) || !active;
        active = true;
        if (!reload && receivers) { redraw(); return START_STICKY; }
        if (!receivers) {
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            f.addAction(Intent.ACTION_SCREEN_ON);
            try {
                Intent sticky = registerReceiver(rx, f);   // 粘性广播：马上给一次当前电量
                receivers = true;
                if (sticky != null) rx.onReceive(this, sticky);
            } catch (Throwable t) { Log.w(TAG, "receiver: " + t); }
            CtlWatch.add(ctl);
        }
        boolean wantClock = p.getBoolean(KEY_CLOCK, false);
        if (wantClock && !clockReceiver) {
            IntentFilter t = new IntentFilter(Intent.ACTION_TIME_TICK);
            t.addAction(Intent.ACTION_TIME_CHANGED); t.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            try { registerReceiver(rx, t); clockReceiver = true; } catch (Throwable ignored) { }
        } else if (!wantClock && clockReceiver) {
            // 同一个 receiver 的两次注册：整个撤掉再只注册电池 / 亮屏
            try { unregisterReceiver(rx); } catch (Throwable ignored) { }
            clockReceiver = false; receivers = false;
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            f.addAction(Intent.ACTION_SCREEN_ON);
            try { registerReceiver(rx, f); receivers = true; } catch (Throwable ignored) { }
        }
        lastSig = null;   // 位置 / 时间开关可能变了：整个重搭一次
        removeViews();
        readStatus();
        HostLink.cmd("status");
        redraw();
        scheduleClockTick();
        return START_STICKY;
    }

    private boolean suppressed() {
        return StatusBarService.suppressedNow();
    }

    private void redraw() {
        android.content.SharedPreferences p = Store.prefs(this, "home");
        if (!p.getBoolean(KEY_ON, false) || p.getBoolean("statusbar", false) || suppressed()) { removeViews(); lastSig = null; return; }
        int pos = MiniLogic.clampPos(p.getInt(KEY_POS, MiniLogic.TOP_RIGHT));
        boolean clock = p.getBoolean(KEY_CLOCK, false);
        Calendar c = Calendar.getInstance();
        String sig = MiniLogic.signature(wifiNow, btNow, btSup, pctNow, chargingNow, MiniLogic.clockMinute(clock, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)), pos);
        if (shown && !MiniLogic.changed(lastSig, sig)) return;   // 没变：什么都不做（不 invalidate，不让显示桥刷）
        lastSig = sig;
        if (shown && btSup != (btIcon != null)) removeViews();
        if (!shown) addViews(pos);
        if (icon != null) icon.set(wifiNow);
        if (btIcon != null) btIcon.setState(btNow);
        if (info != null) {
            String t = MiniLogic.battText(pctNow, chargingNow);
            if (clock) {
                String hm = Ui.clock(this);
                t = t.length() == 0 ? hm : hm + "  " + t;
            }
            info.setText(t);
        }
    }

    private int dp(int v) { return Ui.dp(this, v); }

    private void addViews(int pos) {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        boolean right = MiniLogic.right(pos), top = MiniLogic.top(pos);
        int grav = (top ? Gravity.TOP : Gravity.BOTTOM) | (right ? Gravity.RIGHT : Gravity.LEFT);
        android.content.SharedPreferences sp0 = Store.prefs(this, "home");
        sc = MiniLogic.scale(sp0.getInt(KEY_SIZE, 1)); frame = sp0.getBoolean(KEY_FRAME, true);
        int iconW = px(24), h = px(20), edge = 0;
        // 放在顶上时高度不能超过系统状态栏那一截：占位窗口（TYPE_STATUS_BAR）比状态栏高时，系统把整截顶部画成黑的、小图标也被盖住（PW6 模拟器实测）。
        // 顶上调大只放大文字和宽度；放在底下没有这个限制
        if (top) h = Math.min(h, Math.max(dp(20), StatusBarService.height(this)));   // 贴顶紧凑：清晰易读且不遮挡应用右上角搜索栏/菜单按钮
        icon = new WifiIcon(this);
        icon.set(wifiNow);
        icon.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) toggleWifi();
                return true;
            }
        });
        info = new InfoView(this);
        try {
            if (top) {
                addReserve(h);
            }
            if (top && reserve != null) {   // 占位没加上（老镜像 / 没权限）时应用不让位，白条会盖住应用顶上：不加
                // 占位窗口让系统给应用顶上留出一截（系统按 status_bar_height 留，不是按小图标的高度），这一截在应用窗口外面：
                // 应用不画、我们也只画了角上两小块，其余部分显示成黑色——在自带阅读器里就是顶上一整条黑（#123 / #124，KPW5）。
                // 和完整状态栏一样，用一条不接触摸的白条把让出来的整截盖住；小图标后加，在白条上面。
                // 全屏的应用（系统把状态栏 / 占位窗口藏起来，不让位）不能盖：白条只在系统真的给顶部留了一截时才涂白。
                // 这一条是 LAYOUT_IN_SCREEN 的普通浮窗，系统按当前状态栏在不在给它顶部 inset，状态栏一藏 inset 变 0，白条变透明。
                strip = new View(this);
                strip.setBackgroundColor(Color.TRANSPARENT);
                strip.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                        int c = in.getSystemWindowInsetTop() > 0 ? Color.WHITE : Color.TRANSPARENT;
                        Object was = v.getTag();
                        if (!(was instanceof Integer) || (Integer) was != c) { v.setTag(c); v.setBackgroundColor(c); }
                        return in;
                    }
                });
                int sh = Math.max(h, StatusBarService.height(this));
                WindowManager.LayoutParams sp = lp(WindowManager.LayoutParams.MATCH_PARENT, sh, Gravity.TOP | Gravity.LEFT, 0, 0, true, "VeraMiniStrip");
                // 要 LAYOUT_IN_SCREEN + LAYOUT_INSET_DECOR、不要 LAYOUT_NO_LIMITS：系统才按状态栏给它算内容区（顶部 inset = 让出来的高度，
                // 状态栏藏起来时 = 0）。别的组合下系统浮窗的内容区是整屏，inset 永远是 0（PW6 模拟器实测），白条不会出现
                sp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                sp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR;
                wm.addView(strip, sp);
            }
            WindowManager.LayoutParams ip = lp(iconW, h, grav, edge, edge, false, "VeraMiniWifi");
            wm.addView(icon, ip);
            // 固定宽度（不用 WRAP_CONTENT：窗口大小跟着文字变会让显示桥丢掉这一块）；有时间就宽一点
            boolean withClock = Store.prefs(this, "home").getBoolean(KEY_CLOCK, false);
            int infoW = px(withClock ? 94 : 52);
            WindowManager.LayoutParams tp = lp(infoW, h, grav, edge + iconW, edge, true, "VeraMiniInfo");
            wm.addView(info, tp);
            if (btSup) {
                btIcon = new StatusBarService.BtIconView(this, frame);
                btIcon.glyph = 0.78f;
                btIcon.setState(btNow);
                wm.addView(btIcon, lp(px(20), h, grav, edge + iconW + infoW, edge, true, "VeraMiniBt"));
            }
            shown = true;
        } catch (Throwable t) {
            Log.w(TAG, "cannot add: " + t);
            removeViews();
        }
    }

    private WindowManager.LayoutParams lp(int w, int h, int grav, int x, int y, boolean passThrough, String title) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        if (passThrough) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;   // 电量文字：触摸全部穿到下面的应用
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_PHONE, flags, PixelFormat.TRANSLUCENT);
        p.gravity = grav;
        p.x = x; p.y = y;
        p.windowAnimations = 0;
        p.setTitle(title);
        return p;
    }

    private void toggleWifi() {
        int next = wifiNow == MiniLogic.WIFI_OFF ? 1 : 0;
        HostLink.cmd("wifi " + next);   // 和下拉面板同一条宿主命令（只开关 Wi-Fi，不动飞行模式和蓝牙）；宿主执行完会写 status，图标跟着变
        wifiNow = next == 1 ? MiniLogic.WIFI_NOLINK : MiniLogic.WIFI_OFF;
        redraw();
    }

    private void addReserve(int h) {
        if (reserve != null) {
            try {
                WindowManager.LayoutParams rl = (WindowManager.LayoutParams) reserve.getLayoutParams();
                if (rl.height != h) { rl.height = h; wm.updateViewLayout(reserve, rl); }
            } catch (Throwable ignored) { }
            return;
        }
        View v = new View(this);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_STATUS_BAR,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.windowAnimations = 0;
        p.setTitle("VeraMiniStatusReserve");
        try {
            wm.addView(v, p);
            reserve = v;
            reserving = true;
        } catch (Throwable t) {
            Log.w(TAG, "mini status reserve not added: " + t);
        }
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (!shown) return;
        removeViews();
        lastSig = null;
        redraw();
    }

    private void removeViews() {
        if (wm != null) {
            if (icon != null) try { wm.removeViewImmediate(icon); } catch (Throwable ignored) { }
            if (btIcon != null) try { wm.removeViewImmediate(btIcon); } catch (Throwable ignored) { }
            if (info != null) try { wm.removeViewImmediate(info); } catch (Throwable ignored) { }
            if (reserve != null) try { wm.removeViewImmediate(reserve); } catch (Throwable ignored) { }
            if (strip != null) try { wm.removeViewImmediate(strip); } catch (Throwable ignored) { }
        }
        icon = null; btIcon = null; info = null; reserve = null; strip = null; shown = false; reserving = false;
    }

    private void teardown() {
        active = false;
        removeViews();
        if (receivers || clockReceiver) { try { unregisterReceiver(rx); } catch (Throwable ignored) { } receivers = false; clockReceiver = false; }
        CtlWatch.remove(ctl);
        handler.removeCallbacksAndMessages(null);
        try {
            if (!Store.prefs(this, "home").getBoolean("statusbar", false)) StatusBarService.syncPolicy(this, false);
        } catch (Throwable ignored) { }
    }

    @Override public void onDestroy() { teardown(); super.onDestroy(); }

    /** 电量（和时间）小块：白底细黑框 + 黑字，自己画（不抗锯齿：墨水屏上更干净）。文字没变不重画。 */
    private final class InfoView extends View {
        private final Paint bg = new Paint(), line = new Paint(), txt = new Paint();
        private String text = "";
        InfoView(Context c) {
            super(c);
            bg.setColor(Color.WHITE);
            line.setColor(Color.BLACK); line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(Math.max(1, dp(1)));
            txt.setColor(Color.BLACK); txt.setTextSize(dp(12) * sc); txt.setTextAlign(Paint.Align.CENTER);
            txt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            txt.setAntiAlias(false); txt.setSubpixelText(false);
        }
        void setText(String t) { if (t == null) t = ""; if (!t.equals(text)) { text = t; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            c.drawRect(0, 0, w, h, bg);
            float s = line.getStrokeWidth() / 2f;
            if (frame) c.drawRect(s, s, w - s, h - s, line);
            Paint.FontMetrics fm = txt.getFontMetrics();
            c.drawText(text, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, txt);
        }
    }

    /** Wi-Fi 小图标：连上 = 点 + 三道实线弧；开着没连上 = 点 + 三道虚线弧；关 = 点 + 三道弧上一道斜线。静止，不动画。 */
    private final class WifiIcon extends View {
        private final Paint arc = new Paint(), dot = new Paint(), bg = new Paint(), line = new Paint();
        private int state = MiniLogic.WIFI_NOLINK;
        WifiIcon(Context c) {
            super(c);
            arc.setStyle(Paint.Style.STROKE); arc.setColor(Color.BLACK); arc.setStrokeWidth(Math.max(2, dp(2) * sc));
            dot.setStyle(Paint.Style.FILL); dot.setColor(Color.BLACK);
            bg.setColor(Color.WHITE);
            line.setStyle(Paint.Style.STROKE); line.setColor(Color.BLACK); line.setStrokeWidth(Math.max(1, dp(1)));
        }
        void set(int s) { if (s != state) { state = s; invalidate(); } else if (getWidth() == 0) invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            c.drawRect(0, 0, w, h, bg);
            float s = line.getStrokeWidth() / 2f;
            if (frame) c.drawRect(s, s, w - s, h - s, line);
            float cx = w / 2f, by = h * 0.80f, u = Math.min(w, h) * 0.105f;
            c.drawCircle(cx, by - u * 0.2f, Math.max(1.5f, u * 0.55f), dot);
            if (state == MiniLogic.WIFI_NOLINK) arc.setPathEffect(new android.graphics.DashPathEffect(new float[] { 4, 4 }, 0)); else arc.setPathEffect(null);
            for (int k = 1; k <= 3; k++) {
                float r = u * (0.9f + k * 1.45f);
                c.drawArc(new RectF(cx - r, by - r, cx + r, by + r), 225f, 90f, false, arc);
            }
            if (state == MiniLogic.WIFI_OFF) {
                Paint x = new Paint(); x.setColor(Color.BLACK); x.setStrokeWidth(Math.max(2, dp(2)));
                Paint wx = new Paint(); wx.setColor(Color.WHITE); wx.setStrokeWidth(Math.max(4, dp(4)));
                c.drawLine(w * 0.18f, h * 0.15f, w * 0.82f, h * 0.88f, wx);
                c.drawLine(w * 0.18f, h * 0.15f, w * 0.82f, h * 0.88f, x);
            }
        }
    }
}
