package com.veradroid.manager;

import com.veradroid.manager.core.Json;
import com.veradroid.manager.core.KindleApi;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Wi-Fi：经 VeraHome 的传书 / 管理服务。 */
final class WifiStore implements Store {
    final KindleApi api;
    String model = "";

    WifiStore(KindleApi api) { this.api = api; }

    @Override public String kind() { return WIFI; }
    @Override public String label() { return "Wi-Fi · " + api.host + (api.port != 8080 ? ":" + api.port : "") + (model.isEmpty() ? "" : " · " + model); }
    @Override public boolean cable() { return false; }
    @Override public void close() { }

    @Override public long free() throws IOException {
        return Json.num(api.state(), "free", -1);
    }

    @Override public List<Item> list() throws IOException {
        List<Item> r = new ArrayList<Item>();
        List<Object> fs = api.files();
        if (fs != null) for (Object o : fs) {
            Map<String, Object> m = Json.obj(o);
            if (m == null) continue;
            Item it = new Item();
            it.name = Json.str(m, "name", "");
            it.size = Json.num(m, "size", 0);
            it.time = Json.num(m, "time", 0);
            it.where = "kindle".equals(Json.str(m, "dir", "")) ? "kindle" : "books";
            r.add(it);
        }
        return r;
    }

    @Override public void put(String name, InputStream in, long len, boolean overwrite, KindleApi.Progress p) throws IOException {
        // 服务器遇到同名会自动改名（“书名 (1).epub”），覆盖不了；放 .sh 会被拒绝
        api.upload("kindle", name, in, len, p);
    }

    @Override public void delete(Item it) throws IOException {
        Map<String, Object> m = api.delete(it.where, it.name);
        if (!Json.bool(m, "ok", false)) throw new IOException(Json.str(m, "msg", "删除失败"));
    }

    @Override public boolean exists(String name) throws IOException {
        for (Item it : list()) if ("kindle".equals(it.where) && it.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    @Override public void fetch(String root, String relPath, OutputStream out, KindleApi.Progress p) throws IOException {
        api.fetch(root, relPath, out, p);
    }

    @Override public String readProgress() throws IOException { return api.syncProgress(); }

    @Override public void writeInbox(String name, String json) throws IOException { api.syncInbox(json); }
}
