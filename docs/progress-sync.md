# 阅读进度同步（手机管理 / 电脑管理工具 ↔ VeraDroid 自带阅读器）

Kindle 的书库 `documents` 在 Android 里是 `/data/media/0/KindleLibrary`（三个机型家族都一样），
数据线连上后手机（MTP）和电脑（MTP 或 U 盘模式）都能看到 `documents`。进度通过这里的一个隐藏目录交换：

```
documents/.vdsync/
  progress.json        VeraHome 写（阅读器离开一本书、翻页停下 30 秒、打开书库时），外部工具只读
  inbox/<任意名>.json   外部工具写，VeraHome 打开对应的书时读取并删除（或标记已用）
  books/               可选：外部工具推送的书（VeraHome 书库会扫描 documents，放这里也能读）
```

## progress.json（v1）

```json
{
  "v": 1,
  "device": "VeraDroid 2.0.102 (pw6)",
  "updated": 1797100000000,
  "books": [
    {
      "key": "s123456-1a2b3c4d5e6f7a8b",
      "name": "三体.epub",
      "path": "/data/media/0/Books/三体.epub",
      "size": 123456,
      "title": "三体",
      "percent": 0.4215,
      "chapter": 12,
      "offset": 3456,
      "chapterTitle": "第十二章",
      "snippet": "阅读位置后面的约 40 个字（去掉换行）",
      "ts": 1797100000000
    }
  ]
}
```

- `key`：`s<文件字节数>-<文件前 64 KiB 的 SHA-1 前 16 位十六进制>`。同一本书在不同设备上算出来一样，与文件名、路径无关。
- `percent`：0–1，全书位置（按 VeraHome 的分页：当前页 / 总页数；整本没分完页时按章节估）。
- `chapter` / `offset`：VeraHome 自己的位置（第几章、这一章正文里第几个字），只有 VeraHome 用得上。
- `snippet`：当前页开头往后约 40 个字，外部阅读器用它在自己的文本里找到同一处（先在 percent 附近搜，找不到再全书搜，都找不到才按 percent）。
- `ts`：这条进度的时间（毫秒）。同一本书以 `ts` 新的为准。

## inbox/*.json（外部工具 → VeraHome）

格式同 progress.json（`books` 数组，每条至少有 `key`、`ts`，以及 `percent` 或 `snippet`），另加 `"source": "phone"` / `"pc"`。
文件名随意（建议 `<source>-<ts>.json`），写完再改名为 `.json`（先写 `.tmp`），避免读到半个文件。

VeraHome 在打开一本书时：若 inbox 里有这本书（按 key）且 `ts` 比本机这本书的上次阅读时间新，就跳到那里
（来源是 VeraHome 自己格式的、带 chapter/offset 的直接用；否则用 snippet 在 percent 附近找，再退回 percent），
并提示“已同步到手机上的进度”。用过的条目从 inbox 文件里删掉，文件空了就删文件。

## 约定

- 只认 `.vdsync` 下的普通文件，大小上限 1 MiB；解析失败忽略。
- 外部工具不要改 progress.json；要改进度只写 inbox。

## 经 Wi-Fi 同步（VeraHome 270 起）

先在传书 / 管理网页里用 PIN 登录（`POST /login`，正文 `pin=1234`，得到 `vdt` Cookie；`GET /api/state` 里的 `token` 是 CSRF 令牌）。

- `GET /api/sync/progress`：返回 progress.json 原文；没有时返回 `{"v":1,"books":[]}`。
- `POST /api/sync/inbox`：请求头带 `X-VD-Token`，正文就是一个 inbox 文件的内容（最大 256 KB，`books` 1–2000 条）。Kindle 校验后先写临时文件再改名，存成 `inbox/<source>-<毫秒>.json`。`source` 只保留小写字母和数字，不能是 `veradroid`，默认是 `phone`。成功返回 `{"ok":true,"count":N}`，格式不对返回 400。

## 新旧判断与时钟

手机、电脑和 Kindle 的时钟常常对不上。一个 inbox 条目只要满足下面的条件就会被采用（本机上次阅读时间以打开书之前的那次为准）：

    max(条目的 ts, 这个 inbox 文件在 Kindle 上的修改时间) > 本机上次阅读时间 − 10 分钟

经 Wi-Fi 接口和 MTP 写进来的文件，修改时间都按 Kindle 自己的时钟记，所以即使两边时钟差几小时也能用。条目用掉后就从 inbox 删除，留在 inbox 里的都是还没用过的。

读不懂的 inbox 文件会先跳过，因为 MTP 不能先写临时名再改名，可能读到写了一半的文件。坏了一天以上的文件才删除。
