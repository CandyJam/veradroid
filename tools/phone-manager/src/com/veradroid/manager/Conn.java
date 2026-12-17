package com.veradroid.manager;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.storage.StorageManager;

import com.veradroid.manager.core.KindleApi;
import com.veradroid.manager.core.UsbKind;

import java.util.List;

/** 当前连着的 Kindle（全局只有一个）和数据线识别。 */
final class Conn {
    static final String ACTION_USB_PERMISSION = "com.veradroid.manager.USB_PERMISSION";
    static final int REQ_TREE = 7001;

    private static Store current;
    /** 最近一次识别到的数据线情况（给首页显示） */
    static volatile String usbNote = "";
    static volatile int usbKind = UsbKind.NONE;
    static volatile String usbModel = "";

    private Conn() { }

    static synchronized Store get() { return current; }

    static synchronized void set(Store s) {
        if (current != null && current != s) current.close();
        current = s;
    }

    static synchronized void dropIfCable() {
        if (current != null && current.cable()) { current.close(); current = null; }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("conn", Context.MODE_PRIVATE); }

    /** 插着的 Kindle（亚马逊厂商号）；没有返回 null。 */
    static UsbDevice findKindle(Context c) {
        try {
            UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
            if (um == null) return null;
            for (UsbDevice d : um.getDeviceList().values()) if (kind(d) != UsbKind.NONE) return d;
        } catch (Throwable t) {
            // 没有 USB 主机功能的设备（以及精简过的系统）上 UsbManager 可能是空壳
        }
        return null;
    }

    static int kind(UsbDevice d) {
        int n = d.getInterfaceCount();
        int[] cls = new int[n];
        String[] names = new String[n];
        for (int i = 0; i < n; i++) {
            UsbInterface ui = d.getInterface(i);
            cls[i] = ui.getInterfaceClass();
            names[i] = Build.VERSION.SDK_INT >= 21 ? ui.getName() : null;
        }
        int k = UsbKind.classify(d.getVendorId(), cls, names);
        if (k == UsbKind.NONE && Build.VERSION.SDK_INT >= 21 && UsbKind.looksKindle(d.getProductName(), d.getManufacturerName())) {
            for (int c : cls) { if (c == 8) return UsbKind.MASS; }
            return UsbKind.MTP;
        }
        return k;
    }

    static boolean anyUsb(Context c) {
        try {
            UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
            return um != null && !um.getDeviceList().isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    static void askPermission(Activity a, UsbDevice d) {
        UsbManager um = (UsbManager) a.getSystemService(Context.USB_SERVICE);
        Intent i = new Intent(ACTION_USB_PERMISSION).setPackage(a.getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= 0x02000000;   // FLAG_MUTABLE：系统要往里填结果
        PendingIntent pi = PendingIntent.getBroadcast(a, 0, i, flags);
        try { um.requestPermission(d, pi); } catch (Throwable t) { Ui.toast(a, "这台手机不让访问 USB 设备"); }
    }

    static boolean hasPermission(Context c, UsbDevice d) {
        try { return ((UsbManager) c.getSystemService(Context.USB_SERVICE)).hasPermission(d); } catch (Throwable t) { return false; }
    }

    // ------------------------------------------------------------------ U 盘（存储访问框架）

    static void saveTree(Context c, Uri u) { prefs(c).edit().putString("tree", u.toString()).apply(); }

    /** 以前选过、权限还在的 Kindle 文件夹。 */
    static Uri savedTree(Context c) {
        String s = prefs(c).getString("tree", null);
        if (s == null) return null;
        Uri u = Uri.parse(s);
        List<UriPermission> ps = c.getContentResolver().getPersistedUriPermissions();
        for (UriPermission p : ps) if (p.getUri().equals(u) && p.isWritePermission()) return u;
        return null;
    }

    /** 打开系统的“选择文件夹”。Android 10+ 尽量直接打开那个 U 盘（名字带 Kindle 的可移动存储）。 */
    static void pickTree(Activity a) {
        Intent i = null;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                StorageManager sm = (StorageManager) a.getSystemService(Context.STORAGE_SERVICE);
                List<?> vols = (List<?>) StorageManager.class.getMethod("getStorageVolumes").invoke(sm);
                Object pick = null;
                for (Object v : vols) {
                    boolean removable = (Boolean) v.getClass().getMethod("isRemovable").invoke(v);
                    String desc = String.valueOf(v.getClass().getMethod("getDescription", Context.class).invoke(v, a));
                    if (removable && (pick == null || desc.toLowerCase().contains("kindle"))) pick = v;
                }
                if (pick != null) i = (Intent) pick.getClass().getMethod("createOpenDocumentTreeIntent").invoke(pick);
            } catch (Throwable ignored) { }
        }
        if (i == null) i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            a.startActivityForResult(i, REQ_TREE);
        } catch (Exception e) {
            Ui.alert(a, "打不开选择文件夹", "这台手机没有系统的文件夹选择器，暂时只能用 Wi-Fi 连接。");
        }
    }

    // ------------------------------------------------------------------ Wi-Fi

    static void saveWifi(Context c, KindleApi api) {
        prefs(c).edit().putString("host", api.host).putInt("port", api.port).putString("sid", api.session()).apply();
    }

    static KindleApi lastWifi(Context c) {
        SharedPreferences p = prefs(c);
        String h = p.getString("host", null);
        if (h == null) return null;
        KindleApi a = new KindleApi(h, p.getInt("port", 8080));
        a.setSession(p.getString("sid", ""));
        return a;
    }
}
