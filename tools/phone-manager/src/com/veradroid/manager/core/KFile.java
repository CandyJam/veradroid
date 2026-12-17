package com.veradroid.manager.core;

/** Kindle 上的一个文件 / 文件夹（数据线看到的）。path 是相对 Kindle 根目录（/mnt/us）的路径，用 / 分隔。 */
public final class KFile {
    public final String name, path;
    public final long size, time;
    public final boolean folder;

    public KFile(String path, long size, long time, boolean folder) {
        this.path = path == null ? "" : path;
        int s = this.path.lastIndexOf('/');
        this.name = s >= 0 ? this.path.substring(s + 1) : this.path;
        this.size = size;
        this.time = time;
        this.folder = folder;
    }

    /** 文件夹里的一项 */
    public static KFile in(String dir, String name, long size, long time, boolean folder) {
        return new KFile(KPaths.join(dir, name), size, time, folder);
    }

    @Override public String toString() { return path + (folder ? "/" : "") + " " + size; }
}
