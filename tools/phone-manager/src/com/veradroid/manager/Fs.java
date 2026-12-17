package com.veradroid.manager;

import com.veradroid.manager.core.KFile;
import com.veradroid.manager.core.KindleApi;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * 数据线连着时按路径读写 Kindle（路径相对 USB 看到的根目录 /mnt/us，用 / 分隔，如 veradroid/screensaver/a.png）。
 * MtpStore / SafStore 实现；Wi-Fi 没有。U 盘模式下用户只选了 documents 时，只有 documents/ 下面的路径能用。都会阻塞，别在主线程调。
 */
interface Fs {
    /** 能不能访问整个根目录 */
    boolean fullRoot();
    /** 列目录（"" = 根目录）；没有这个目录返回 null */
    List<KFile> ls(String dir) throws IOException;
    /** 文件 / 文件夹信息；没有返回 null */
    KFile stat(String path) throws IOException;
    /** 读到 out（不关 out） */
    void read(String path, OutputStream out, KindleApi.Progress p) throws IOException;
    /** 写文件：上级文件夹没有就建，同名的先删掉。会关掉 in。 */
    void write(String path, InputStream in, long len, KindleApi.Progress p) throws IOException;
    /** 删文件或整个文件夹；本来就没有不算错 */
    void remove(String path) throws IOException;
}
