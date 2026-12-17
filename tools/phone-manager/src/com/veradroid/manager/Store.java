package com.veradroid.manager;

import com.veradroid.manager.core.KindleApi;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/** 一台连上的 Kindle：数据线（MTP / U 盘）或 Wi-Fi。所有方法都会阻塞，别在主线程调。 */
interface Store {
    String MTP = "mtp", USB = "usb", WIFI = "wifi";

    final class Item {
        String name;
        long size, time;
        /** "kindle" = Kindle 书库（documents）；"books" = 安卓的 Books 文件夹（只有 Wi-Fi 能看到） */
        String where = "kindle";
        Object handle;

        String whereText() { return "books".equals(where) ? "安卓 Books" : "Kindle 书库"; }
    }

    String kind();
    /** 给用户看的连接描述，比如“数据线（MTP）· Kindle Paperwhite” */
    String label();
    /** documents 所在存储的剩余空间；不知道返回 -1 */
    long free() throws IOException;
    /** documents 里（不含隐藏文件）的文件；Wi-Fi 还带安卓 Books 里的 */
    List<Item> list() throws IOException;
    /** 放进 documents 根目录。overwrite=false 时同名就自动改名 */
    void put(String name, InputStream in, long len, boolean overwrite, KindleApi.Progress p) throws IOException;
    void delete(Item it) throws IOException;
    /** documents 下是否有这个文件 */
    boolean exists(String name) throws IOException;
    /** root = "kindle"（相对 documents）或 "sdcard"（相对安卓 /data/media/0，只有 Wi-Fi 支持） */
    void fetch(String root, String relPath, OutputStream out, KindleApi.Progress p) throws IOException;
    /** documents/.vdsync/progress.json 的内容；没有这个文件返回 null */
    String readProgress() throws IOException;
    /** 写 documents/.vdsync/inbox/&lt;name&gt; */
    void writeInbox(String name, String json) throws IOException;
    /** 能不能往 documents 放安装脚本（只有数据线可以，Wi-Fi 传书服务不收 .sh） */
    boolean cable();
    void close();
}
