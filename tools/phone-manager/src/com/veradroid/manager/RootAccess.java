package com.veradroid.manager;

import com.veradroid.manager.core.Jailbreak;
import com.veradroid.manager.core.KindleApi;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 数据线连接能看到 Kindle 根目录时（越狱向导要用：删 .bin、写占位文件、读 system/version.txt）。都会阻塞，别在主线程调。 */
interface RootAccess {
    /** 能不能访问根目录（U 盘模式下用户只选了 documents 时不行） */
    boolean hasRoot();
    List<Jailbreak.Entry> listRoot() throws IOException;
    /** documents 里的全部（含文件夹） */
    List<Jailbreak.Entry> listDocs() throws IOException;
    /** 删根目录下的一个文件或文件夹（文件夹连里面的一起删） */
    void deleteRoot(String name) throws IOException;
    /** 读根目录下的小文本文件（相对路径，如 system/version.txt）；没有返回 null */
    String readText(String rel, int max) throws IOException;
    /** 在根目录写一个全 0 的文件；cancel 置 true 时尽快停（MTP 要等这一块传完）并删掉写了一半的文件 */
    void writeZeros(String name, long size, KindleApi.Progress p, AtomicBoolean cancel) throws IOException;
}
