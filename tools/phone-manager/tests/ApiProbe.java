import com.veradroid.manager.core.Discovery;
import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KindleApi;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 用手机端真正的 HTTP 客户端（core/KindleApi）去打一台开着传书服务的 VeraDroid（模拟器或真机），验证接口真实可用。
 * java -cp out ApiProbe <host> <port> <pin> [badpin]
 * 会在 Kindle 书库（documents）里放一个 vdphone-probe-*.txt 再删掉；不改别的东西。
 */
public class ApiProbe {
    static int pass, fail;

    static void ok(String what, boolean b, Object detail) {
        if (b) pass++; else fail++;
        System.out.println((b ? "PASS " : "FAIL ") + what + (detail == null ? "" : "  -> " + detail));
    }

    public static void main(String[] a) throws Exception {
        String host = a[0];
        int port = Integer.parseInt(a[1]);
        String pin = a[2];

        ok("probe 认得服务（未登录 401 login:true）", KindleApi.probe(host, port, 2000), null);
        ok("probe 空端口返回 false", !KindleApi.probe(host, port + 7, 800), null);
        List<String> scan = Discovery.subnet("10.0.0.5");
        ok("subnet /24 = 253 个地址", scan.size() == 253, scan.size());

        KindleApi api = new KindleApi(host, port);
        api.login(pin);
        ok("登录拿到会话 Cookie", api.loggedIn(), api.session().length() + " 字符");
        Map<String, Object> st = api.state();
        ok("/api/state 有 token / name / free", st.containsKey("token") && st.containsKey("name") && st.containsKey("free"),
            "name=" + st.get("name") + " home=" + st.get("home") + " free=" + st.get("free") + " locked=" + st.get("locked"));

        // 会话复用（App 重启后用保存的 sid）
        KindleApi again = new KindleApi(host, port);
        again.setSession(api.session());
        ok("保存的会话可以直接复用", Json.str(again.state(), "token", "").length() > 0, null);

        // 上传 → 列表 → 下载比对 → 删除
        String name = "vdphone-probe-" + System.currentTimeMillis() + ".txt";
        byte[] data = ("第一章 测试\n这是手机管理软件的接口测试文件。\n" + name + "\n").getBytes("UTF-8");
        Map<String, Object> up = api.upload("kindle", name, new ByteArrayInputStream(data), data.length, null);
        ok("上传到 Kindle 书库（to=kindle）", Json.bool(up, "ok", false), Json.write(up));
        boolean listed = false;
        for (Object o : api.files()) {
            Map<String, Object> m = Json.obj(o);
            if (name.equals(Json.str(m, "name", "")) && "kindle".equals(Json.str(m, "dir", ""))) listed = Json.num(m, "size", -1) == data.length;
        }
        ok("/api/files 里能看到（dir=kindle、大小一致）", listed, null);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        api.fetch("kindle", name, bo, null);
        ok("/api/fs/get?root=kindle 下载回来内容一致", Arrays.equals(data, bo.toByteArray()), bo.size() + " 字节");

        try { api.upload("kindle", "evil.sh", new ByteArrayInputStream("#!/bin/sh\n".getBytes()), 10, null); ok("上传 .sh 被拒绝", false, "居然成功"); }
        catch (KindleApi.ApiException e) { ok("上传 .sh 被拒绝", true, e.getMessage()); }

        Map<String, Object> del = api.delete("kindle", name);
        ok("/api/delete 删除", Json.bool(del, "ok", false), Json.write(del));
        boolean gone = true;
        for (Object o : api.files()) if (name.equals(Json.str(Json.obj(o), "name", ""))) gone = false;
        ok("删除后列表里没了", gone, null);

        // CSRF：令牌错了要 403，客户端自动重取
        Map<String, Object> ov = api.get("/api/overview");
        Map<String, Object> hi = Json.obj(ov.get("hostinfo"));
        ok("/api/overview", Json.bool(ov, "ok", false), "android=" + ov.get("android") + " home=" + ov.get("home") + " model=" + Json.str(hi, "model", "") + " vd=" + Json.str(hi, "vdversion", "") + " status.light=" + Json.str(Json.obj(ov.get("status")), "light", "?") + "/" + Json.str(Json.obj(ov.get("status")), "lightmax", "?"));
        List<Object> apps = Json.arr(api.get("/api/apps").get("apps"));
        ok("/api/apps", apps != null, apps == null ? null : apps.size() + " 个");
        byte[] png = api.getBytes("/api/screenshot?t=1", 32 * 1024 * 1024);
        ok("/api/screenshot 是 PNG", png.length > 8 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G', png.length + " 字节");
        Map<String, Object> log = api.get("/api/log?n=20&which=main");
        ok("/api/log", log.containsKey("ok"), Json.bool(log, "ok", false) ? Json.str(log, "text", "").length() + " 字符" : Json.str(log, "msg", ""));
        Map<String, Object> dr = api.get("/api/diag/result");
        ok("/api/diag/result", Json.bool(dr, "ok", false), Json.write(dr));
        Map<String, Object> ss = api.get("/api/sys/settings");
        ok("/api/sys/settings", Json.bool(ss, "ok", false), null);
        Map<String, Object> st2 = Json.obj(ov.get("status"));
        if ("1".equals(Json.str(st2, "haslight", ""))) {
            long cur = Json.num(st2, "light", 0);
            Map<String, Object> l = api.post("/api/sys/light", Json.map("what", "light", "value", cur));
            ok("/api/sys/light（设回原值 " + cur + "）", Json.bool(l, "ok", false), Json.write(l));
        } else {
            Map<String, Object> l = api.post("/api/sys/light", Json.map("what", "light", "value", 999L));
            ok("/api/sys/light 越界被拒（POST + CSRF 通路）", !Json.bool(l, "ok", true), Json.write(l));
        }

        // 进度同步的 Wi-Fi 接口（Kindle 端还没实现时应给出中文提示）
        try { String p = api.syncProgress(); ok("/api/sync/progress", true, p.length() + " 字节"); }
        catch (KindleApi.ApiException e) { ok("/api/sync/progress 未实现时给出中文提示", e.code == 404, e.getMessage()); }

        // 登出后（错的会话）应 401
        KindleApi stale = new KindleApi(host, port);
        stale.setSession("0000");
        try { stale.state(); ok("错会话 401", false, null); } catch (KindleApi.ApiException e) { ok("错会话 401", e.code == 401, e.getMessage()); }

        if (a.length > 3) {
            KindleApi bad = new KindleApi(host, port);
            try { bad.login(a[3]); ok("错 PIN 被拒绝", false, "居然登录了"); }
            catch (KindleApi.ApiException e) { ok("错 PIN 被拒绝（中文原因）", e.code == 401 || e.code == 429, e.code + " " + e.getMessage()); }
        }

        System.out.println("ApiProbe: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
