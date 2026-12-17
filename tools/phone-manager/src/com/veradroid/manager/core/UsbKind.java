package com.veradroid.manager.core;

/** 插上来的 USB 设备是不是 Kindle、走 MTP 还是 U 盘。 */
public final class UsbKind {
    /** Amazon / Lab126 的 USB 厂商号 */
    public static final int AMAZON_VID = 0x1949;
    public static final int NONE = 0, MTP = 1, MASS = 2;

    private UsbKind() { }

    /**
     * @param classes 各个接口的 class；names 各个接口的名字（可以有 null）
     */
    public static int classify(int vendorId, int[] classes, String[] names) {
        boolean mass = false, mtp = false;
        for (int i = 0; i < classes.length; i++) {
            int c = classes[i];
            String n = names != null && i < names.length && names[i] != null ? names[i].toUpperCase() : "";
            if (c == 8) mass = true;                       // USB Mass Storage
            if (c == 6 || n.contains("MTP")) mtp = true;   // Still Image（MTP/PTP），或厂商自定义但接口名叫 MTP
        }
        if (vendorId != AMAZON_VID) {
            // 不是亚马逊的设备：只有明确是 MTP 且名字里有 Kindle 时才认（由调用方判断产品名）
            return NONE;
        }
        if (mtp) return MTP;
        if (mass) return MASS;
        // 亚马逊设备但没有认得的接口：新固件有时用厂商自定义 class 255，按 MTP 试
        for (int c : classes) if (c == 255) return MTP;
        return NONE;
    }

    public static boolean looksKindle(String product, String manufacturer) {
        String p = (product == null ? "" : product) + " " + (manufacturer == null ? "" : manufacturer);
        p = p.toLowerCase();
        return p.contains("kindle") || p.contains("amazon");
    }
}
