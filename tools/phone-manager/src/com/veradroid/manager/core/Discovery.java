package com.veradroid.manager.core;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** 在手机所在的局域网（/24）里找开着传书服务的 Kindle：挨个问 http://IP:8080/api/state。 */
public final class Discovery {
    public interface Listener {
        void found(String host, int port);
        void progress(int done, int total);
    }

    private final AtomicBoolean cancelled = new AtomicBoolean();

    public void cancel() { cancelled.set(true); }

    /** 手机自己的 IPv4 地址（排除 127.x、169.254.x、移动网络常见的 10.x 运营商地址不排除）。 */
    public static List<String> localIPv4() {
        List<String> r = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> it = NetworkInterface.getNetworkInterfaces();
            if (it == null) return r;
            for (NetworkInterface ni : Collections.list(it)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName() == null ? "" : ni.getName().toLowerCase();
                if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun") || n.startsWith("dummy")) continue;   // 移动数据 / VPN
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    String s = a.getHostAddress();
                    if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("ap") || n.startsWith("swlan")) r.add(0, s); else r.add(s);
                }
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** 同一个 /24 里的所有地址（自己除外）。 */
    public static List<String> subnet(String ip) {
        List<String> r = new ArrayList<String>();
        int dot = ip.lastIndexOf('.');
        if (dot < 0) return r;
        String pre = ip.substring(0, dot + 1);
        for (int i = 1; i < 255; i++) {
            String h = pre + i;
            if (!h.equals(ip)) r.add(h);
        }
        return r;
    }

    /** 阻塞直到扫完（约 5–10 秒）。 */
    public void scan(List<String> myIps, final Listener l) {
        Set<String> hosts = new LinkedHashSet<String>();
        for (String ip : myIps) hosts.addAll(subnet(ip));
        final int total = hosts.size() * KindleApi.PORTS.length;
        final AtomicInteger done = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(64);
        // 先扫 8080（绝大多数情况），再扫备用端口
        for (final int port : KindleApi.PORTS) {
            for (final String h : hosts) {
                pool.execute(new Runnable() {
                    @Override public void run() {
                        if (!cancelled.get() && KindleApi.probe(h, port, 700)) l.found(h, port);
                        l.progress(done.incrementAndGet(), total);
                    }
                });
            }
        }
        pool.shutdown();
        try { pool.awaitTermination(60, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        pool.shutdownNow();
    }
}
