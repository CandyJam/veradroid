package com.veradroid.manager.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;

/**
 * 书的身份（docs/progress-sync.md）：s&lt;文件字节数&gt;-&lt;文件前 64 KiB 的 SHA-1 前 16 位十六进制&gt;。
 * 与文件名、路径无关，Kindle 和手机算出来一样。
 */
public final class BookKey {
    public static final int HEAD = 64 * 1024;

    private BookKey() { }

    public static String of(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try { return of(in, f.length()); } finally { in.close(); }
    }

    /** {@code in} 从文件开头读；只读前 64 KiB。{@code size} 是整个文件的字节数。 */
    public static String of(InputStream in, long size) throws IOException {
        byte[] head = new byte[HEAD];
        int n = 0;
        while (n < HEAD) {
            int k = in.read(head, n, HEAD - n);
            if (k < 0) break;
            n += k;
        }
        return of(head, n, size);
    }

    public static String of(byte[] head, int len, long size) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(head, 0, Math.min(len, HEAD));
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder("s").append(size).append('-');
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
