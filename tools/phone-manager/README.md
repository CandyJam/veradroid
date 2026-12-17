# VeraDroid 管家（安卓手机端管理软件）

给不懂技术的用户用的安卓 App：用数据线或 Wi-Fi 连上 Kindle，一键安装 / 更新 VeraDroid、传书、看 Kindle 上的阅读进度、在手机上接着读再同步回去、常用管理。界面全部简体中文。

- 包名 `com.veradroid.manager`，版本 0.3.0（versionCode 3）
- minSdk 21（Android 5.0），targetSdk 33（Android 13）——新手机能装；用 API 25 的 android.jar 编译，26 以后的接口（存储卷、广播注册标志等）用反射调用

## 功能

| 页面 | 做什么 |
|---|---|
| 首页 | 插上 Kindle 自动识别（亚马逊 USB 厂商号 0x1949）：MTP 弹系统授权框；U 盘模式引导用户在系统“选择文件夹”里选中 Kindle（Android 10+ 直接打开那个 U 盘）。显示连接方式、机型、剩余空间。也可 Wi-Fi 连接；上次的 Wi-Fi 会话还有效就自动连上。 |
| 用 Wi-Fi 连接 | 输入 IP + PIN；“自动搜索”扫手机所在 /24 网段的 8080 / 8081 / 8090 端口（未登录时 `/api/state` 回 401 `{"login":true}` 就是 VeraDroid）。 |
| 一键越狱 | `JailbreakActivity` + `core/Jailbreak.java`（规则和电脑助手 `src/core/jailbreak.js` 一致，见那边 README 的“一键越狱向导”）：选机型 + 固件（读 `system/version.txt`，读不到让用户填）→ 推荐 SpiderCat / Véra（Shadow 等只给教程）→ 确认后自动删根目录 `*.bin` / `update.bin.tmp.partial`、写 `VeraDroid-越狱占位*.dat` 到剩约 70 MB（进度框可取消；MTP 用手机缓存里的稀疏文件整块发）、从 kindlemodding.org 现下载 spidercat.azw3，或 Véra 的 fontcal.azw3 + `vera/books/<机型代号>-<固件>-jb.azw3`（全小写；不用再在 Kindle 浏览器里下载）放进 documents → 分步说明 → 拔线重启再插回自动检查 → 判断成功（或用户答“有”）后自动收尾、不再单独确认：删占位文件、根目录 `*.bin` / `update.bin.tmp.partial`、documents 里越狱用的书（spidercat / fontcal / `*-jb.azw3` 和它们的 `.sdr`）→ 直接进安装页。Véra 适用范围按固件表 `VERA_FW`（抄自电脑助手 `jailbreak.js`，打开向导时后台从 kindlemodding.org/vera 网页刷新，离线用内置表）；固件不在表里但在范围内时用最近的旧版本，界面标“不保证”；“比所有方法都新”按表里最高固件（目前 5.20.3）。数据线是 MTP 时按序列号认出具体机型（KT5 / KT6、Scribe 1 / 2 分开选）；认出机型和固件、只有一种能自动准备的方法时跳过“选方法”页直接进准备页（准备页有“换个方法”）。进度存在 SharedPreferences，插线时系统把首页拉到前面也能从首页“继续越狱向导”。根目录读写走新接口 `RootAccess`（MtpStore / SafStore 实现；U 盘模式要选 Kindle 最外层，只选了 documents 会提示重选）。首页数据线连上后按 USB 里看到的情况给主按钮：已装 → 更新；像越狱过 → 安装；看不出 → 一键越狱。 |
| 一键安装 / 更新 | 选机型（和官网安装向导的 9 个机型按钮一致）→ 完整版 / Mini → 首次安装 / 更新 → 从官网下 zip、取出对应脚本、经数据线写进 `documents/` → 画一个 Kindle 书库示意图并分 4 步说明“拔线、连 Wi-Fi、在书库点「脚本的 # Name」、等装完”。显示官网最新版本号。机型和数据线类型对不上（例如选了 PW4 却是 MTP）会提醒。 |
| 传书 | 系统文件选择器多选书 → 放进 Kindle 的 `documents`（数据线：MTP / U 盘；Wi-Fi：`/api/upload?to=kindle`），带进度条；列出、删除 Kindle 上的书；TXT / EPUB 可“拉到手机读”。 |
| 阅读进度 | 读 `documents/.vdsync/progress.json`：书名、进度条、百分比、章节、时间、snippet。“拉到手机，从这里接着读”：手机书架里按 key 找同一本书，没有就从 Kindle 拉（核对 key），打开阅读器后按 snippet（先 percent 附近、再全书、最后按 percent）定位。手机上读过的书可一键“同步回 Kindle”（写 inbox）。 |
| 手机上读书 | 书架（应用私有目录）、从手机文件添加 TXT / EPUB；阅读器：分页、点左 / 右翻页（也可左右滑、音量键）、点中间出菜单（字号、目录、进度条跳转、同步回 Kindle）、记住位置。 |
| Kindle 管理（Wi-Fi） | 概况（机型、固件、VeraDroid / 桌面版本、电量、IP、存储）、截屏、前光亮度、应用列表（打开 / 卸载）、日志、诊断上传（拿编号）、重启 VeraDroid、回到原生 Kindle；“打开完整管理网页”内嵌 Kindle 自己的网页（WebView 直接带上会话 Cookie，不用再输 PIN；网页里的上传 / 下载也能用）。 |

### 0.3 新功能（规格：`docs/manager-0.3-spec.md`）

首页按“开始 / 书与阅读 / 个性化 / 维护”四组排成两列小格子。凡是往 Kindle 写或删的，都先列出要动的文件再确认。
路径都相对 USB 看到的根目录（/mnt/us）；按路径读写走新接口 `Fs`（MtpStore / SafStore 实现，U 盘模式只选了 documents 时只能动 documents 下面）。

| 页面 | 做什么 | 连接 |
|---|---|---|
| 体检 `HealthActivity` | 型号（`veradroid/model`，models.js 同一张表）、固件（`system/version.txt`）、剩余空间、VeraDroid 版本对比网站 `bootstrap-pw6/k49/legacy.json` 的 `version`（Mini 看 `mini-latest.json` 的 `build`；离线就是“查不到最新版”）、根目录升级包 `*.bin` / `update.bin.tmp.partial`、越狱占位文件（都能一键删）、空间占用分类（书 / VeraDroid 程序 / system/veradroid 数据 / veradroid/backup 备份 / 其他；最多数 6 万个文件或 40 秒）。每项“正常 / 建议处理”+ 一句话 | 数据线全项；Wi-Fi 用 `/api/overview` 只查型号、固件、版本、空间 |
| 备份与恢复 `BackupActivity` | 勾选 书 / 标注 / 阅读进度（documents/.vdsync）/ VeraDroid 设置备份（veradroid/backup/*.tgz）/ 屏保 / 字体（veradroid/fonts + fonts）/ 词典，打包成 `Kindle备份-日期.zip`（`java.util.zip`，带 `manifest.json`）存到手机“下载/VeraDroid”。恢复：选 zip → 按类勾选 → 同名的问“跳过同名的 / 全部覆盖” → 列清单确认 → 写回。只认白名单前缀下的路径（不认 `..`、绝对路径、`.sh`） | 数据线 |
| 屏保 `SaverActivity` | 相册多选 → 按机型分辨率（认不出就让选 1264×1680 / 1236×1648 / 1072×1448 等）居中铺满或完整显示加白边 → 8 位灰度（可提亮、加对比）→ 自己写的灰度 PNG → 预览确认 → `veradroid/screensaver/`。列出已有的（缩略图）、删除（`default.png` 不让删） | 数据线（要能看到根目录） |
| 字体 `FontsActivity` | 列出 `veradroid/fonts`（VeraDroid 的 /sdcard/Fonts）和 `fonts/`（Kindle 原生阅读器）；加 TTF / OTF / TTC 时选给谁用；删除 | 数据线；Wi-Fi 只能给 VeraDroid 加（传书服务把字体放进 Fonts） |
| 词典 `DictActivity` | 从 zip（可多选，也可直接多选 .ifo/.idx/.dict 文件）或手机上的文件夹添加 StarDict 词典：先拷到手机缓存，按同名分组，校验 .ifo / .idx(.gz) / .dict(.dz) 齐全、.ifo 格式、idxfilesize，读出书名和词条数 → `documents/dict/<书名>/`；列出、删除 | 数据线 |
| 装应用 `AppsActivity` | 从手机文件选 APK，或从手机已装的应用里拷出（拆分安装包的会提示装不上）→ `veradroid/apps/<包名>.apk`（下次启动 VeraDroid 由 afterboot.sh 自动装、装好即删）；列出排队中的、可取消 | 数据线；Wi-Fi 时经 `/api/upload` 直接装 |
| 书籍工具 `BookToolsActivity` | 书库整理：按时间 / 大小 / 格式 / 名字排序，勾选批量删。重复书：同大小的再算整本 SHA-1（默认勾较新的副本）+ 同名不同格式。TXT 乱码：自己写的识别（`core/TextEncoding`：BOM → ASCII → 严格 UTF-8 → GBK / GB18030 / Big5 / UTF-16 逐个严格解码，按常用字占比打分）转成带 BOM 的 UTF-8；数据线时原文件另存 `xx.txt.orig` 再覆盖，Wi-Fi 另存“书名（UTF-8）.txt”；也能从手机选 TXT 转好再放进 Kindle | 都可以 |
| 笔记导出 `NotesActivity` | `documents/My Clippings.txt`（中英文固件格式）→ 每本书一个 Markdown（书名、作者、页码 / 位置、时间、标注，笔记挂到对应标注下，去重，书签不要）；数据线能看到时把 VeraDroid 阅读器的笔记 `system/veradroid/data/media/0/VeraDroid/notes/*.md`（BookNotes.java 的 /sdcard/VeraDroid/notes）一起带上。单本“分享”，或全部打包存到手机下载目录 | 都可以（VeraDroid 笔记要数据线） |

纯逻辑都在 `core/`：`Health`、`Clippings`、`TextEncoding`、`StarDict`、`SaverMaker`（分辨率、裁切矩形、灰度、PNG 编码）、`BackupManifest`、`BookTools`、`KPaths`、`KFile`。没有加任何第三方依赖。

新权限：`WRITE_EXTERNAL_STORAGE`（maxSdkVersion 28，只有 Android 6–9 存下载目录时运行时申请）、`QUERY_ALL_PACKAGES`（列出手机已装应用）；`largeHeap`（屏保处理大图）。

### 机型 → 安装脚本（来自官网 `templates/install.html`、`static/install-picker.js`、`templates/mini.html`、`static/bootstrap*.json`）

| 机型 | 系 | 安装包 | 首次安装放进 documents | 更新 |
|---|---|---|---|---|
| PW6、PW7、Colorsoft / Scribe Colorsoft | pw6 | `https://veradroid.wenjin.jp/VeraDroid.zip` | `VeraDroid.sh`（书库显示「VeraDroid 安装（在线）」） | 同 zip 里的 `VeraDroid-Update.sh`（「VeraDroid 更新」） |
| PW5、KT5 / KT6、Scribe 2022/2024 | k49 | `/static/VeraDroid-Experimental.zip` | `VeraDroid-Experimental.sh`（「VeraDroid 安装（在线，实验机型）」） | `VeraDroid-Update.sh` |
| PW2 / PW3 / PW4、KT4、Voyage、Oasis 2/3 | legacy | `/static/VeraDroid-Legacy.zip` | `VeraDroid-Legacy.sh`（「VeraDroid 安装（在线，老机型）」） | `VeraDroid-Update.sh` |
| 任意（Mini 极简版） | — | `/static/VeraDroid-Mini.zip` | `VeraDroid-Mini-Install.sh`（「VeraDroid Mini 安装」，再运行一次即原地更新） | 同左 |

版本号：pw6 看 `/static/bootstrap.json`，k49 看 `/static/bootstrap-k49.json`，legacy 看 `/static/bootstrap-legacy.json`，Mini 看 `/static/mini-latest.json` 的 `build`。书库显示名直接读脚本头的 `# Name:`，官网改名也跟得上。

### 进度同步（严格按 `docs/progress-sync.md`）

- key = `s<字节数>-<前 64 KiB 的 SHA-1 前 16 位十六进制>`（`core/BookKey.java`）
- 只读 `progress.json`，同一 key 取 `ts` 最新的；超过 1 MiB 拒绝
- 写 `inbox/phone-<ts>.json`：`{"v":1,"source":"phone","device":…,"updated":…,"books":[{key,name,title,percent,snippet,ts}]}`；
  U 盘（存储访问框架）先写 `phone-<ts>.tmp` 再改名；**MTP 协议没有改名操作，直接写 `.json`**——插着数据线时 Kindle 停在原生界面、VeraHome 不在运行，不会读到半个文件
- snippet = 当前页开头往后 40 个字（去掉换行）
- **Wi-Fi 同步需要 Kindle 端加两个接口**（现在的 `/api/fs/*` 拒绝以点开头的路径，读不到 `.vdsync`）。手机端已经按下面的约定实现，Kindle 端没实现时提示“请用数据线”：
  - `GET /api/sync/progress` → 原样返回 `documents/.vdsync/progress.json`（200，`application/json`；没有文件可回 200 空 `{"v":1,"books":[]}`）
  - `POST /api/sync/inbox`（需要 `X-VD-Token`）正文就是一个 inbox 文件的 JSON → Kindle 写成 `inbox/<source>-<ts>.json`（先 .tmp 再改名），回 `{"ok":true}`

## 构建


```
./build.sh test     # 只跑核心逻辑单元测试（tests/CoreTest.java）
./build.sh probe <host> <port> <pin> [错pin]   # 用手机端的 HTTP 客户端打一台开着传书服务的 VeraDroid（tests/ApiProbe.java）
```

流程：`aapt package`（prebuilts/sdk/25/android.jar）→ `javac -source 1.7 -target 1.7` → `dx` → `zipalign -f 4` → `signapk.jar --min-sdk-version 21`（v1 + v2 签名）→ 校验 zipalign / jarsigner / APK Sig Block。整个过程 nice 12、限 2 核 2 GB，临时文件在容器的 /tmp，结束即删。

源码只用 Java 7 语法（AOSP 7.1 的 dx 1.12），不依赖 AndroidX / Gradle；界面全部用代码搭（`Ui.java`）。

### 签名

`keys/release.pk8` + `keys/release.x509.pem` 是给这个 App 新生成的 RSA-2048 key（自签名，30 年），**不是**平台 key。
证书 SHA-256 指纹：`9C:02:CC:BC:62:90:1E:99:9F:A8:48:5C:CD:7D:F1:64:09:33:19:30:B7:E8:00:AD:CB:83:81:60:C7:33:3C:80`。
以后的版本必须用同一把 key 签，用户才能覆盖安装。私钥不进 git（`.gitignore` 排除了 `keys/*.pk8`），仓库外另存一份在开发机的 `~/.veradroid-keys/phone-manager/`；编译前把它放回 `keys/`。

## 安装

把 `out/VeraDroid-Manager.apk` 发到手机，点开安装（需要允许“安装未知来源应用”）。或 `adb install out/VeraDroid-Manager.apk`。

## 目录

```
AndroidManifest.xml  res/            清单、图标、USB 设备过滤（vendor-id 6473 = 0x1949）
src/com/veradroid/manager/core/      纯 Java，可在电脑上测试：Json、BookKey、Locator、Progress、Installer、KindleApi、Discovery、BookText、UsbKind、Jailbreak、
                                     Health、Clippings、TextEncoding、StarDict、SaverMaker、BackupManifest、BookTools、KPaths、KFile
src/com/veradroid/manager/           安卓界面与连接：MainActivity、WifiActivity、InstallActivity、BooksActivity、ProgressActivity、ShelfActivity、
                                     ReaderActivity、AdminActivity、WebActivity、JailbreakActivity、HealthActivity、BackupActivity、SaverActivity、FontsActivity、
                                     DictActivity、AppsActivity、BookToolsActivity、NotesActivity；Store（连接抽象）= MtpStore / SafStore / WifiStore，
                                     Fs / RootAccess（数据线按路径读写）；Conn、Lib、Sync、Ui、FsUtil、Downloads
tests/CoreTest.java  tests/ApiProbe.java  tests/fixtures/（官网 4 个安装 zip 的副本，测试“真包里有没有这个脚本”）
```

## 已验证 / 未验证

（详细结果见本文件末尾“验证记录”）

已验证：
- 编译通过、APK 打包签名（v1+v2）、zipalign 通过，`aapt dump badging`：minSdk 21 / targetSdk 33
- Wi-Fi 接口：见“验证记录”

未验证（没有真机 / 真手机）：
- 数据线 MTP（`android.mtp.MtpDevice` 列目录 / 上传 / 下载 / 删除 / 建 `.vdsync/inbox`），尤其 Kindle 的 MTP 是否列出以点开头的 `.vdsync` 目录
- U 盘模式经存储访问框架读写、`renameDocument`、剩余空间查询；各家手机的 OTG 行为
- USB 授权弹窗、插线时系统“用 VeraDroid 管家打开”的自动关联
- 一键安装后在真 Kindle 书库点脚本真的能装（脚本本身是官网的，这里只负责放进去）
- 局域网自动搜索在真路由器下的速度（模拟器里只验证了单个地址探测）
- 阅读器在各种屏幕尺寸、超大 TXT（几十 MB）下的分页性能

## 已知限制

- **iPhone / iPad 不支持**（这是安卓 App；iOS 也不能当 USB 主机访问 MTP 设备）。
- 安装 / 更新只能用数据线：Kindle 的 Wi-Fi 传书服务出于安全拒收 `.sh`。
- 经 MTP 往 Kindle 写文件需要 Android 7.0+（`sendObjectInfo` / `sendObject` 是 API 24）；更老的手机只能读或用 Wi-Fi。
- 数据线连着时 Kindle 必须在原生书库界面；VeraDroid 运行中插线不会出现 USB 连接（官网说明）。
- 有些手机自带的“文件传输 / MTP”服务会抢占设备，需要关掉文件管理器后重插。
- 在线安装要 Kindle 能联网；离线整包（150 MB+）暂不支持经手机放入。
- 手机阅读器只认 TXT / EPUB 的文字（不显示图片、排版从简）；MOBI / AZW3 / PDF 只能传，不能在手机上读。
- Wi-Fi 进度同步依赖 Kindle 端的新接口（见上文）。
- MTP 写 inbox 没法“先 .tmp 再改名”（协议不支持改名），理由见上文。
- 局域网搜索只扫手机所在的 /24 网段；路由器开了“AP 隔离 / 访客网络”时搜不到，需要手动输 IP。

## 验证记录（0.3.0 补充：一键越狱更傻瓜，2026-12-13）

- `./build.sh test`：`CoreTest: 508 passed, 0 failed`（越狱用例改成 models.js 机型 id；新增 Véra 书地址 / 小写 / 最近旧版本 / 表外、veraMax、网页解析刷新表、
  只有一种自动方法、越狱用的书和 .sdr 清理清单、机型 id ↔ 越狱分组、序列号认机型）。
- `./build.sh`：zipalign、v1+v2 签名通过；versionCode 3 / versionName 0.3.0。`out/VeraDroid-Manager.apk` sha256 `d68583745d115244b85762f46c1d5ab906ffb87d1c5d30fdf9c1bf0ec8ae9b1c`（约 183 KB）。
- 没验证（没有真机）：Véra 书实际下载（kindlemodding.org 上 `<代号>-<固件>-jb.azw3` 是否都存在）、网页刷新表、MTP 序列号认机型、自动跳过选方法页、越狱后自动收尾删书 / .sdr。

## 验证记录（0.3.0，体检 / 备份 / 屏保 / 字体 / 词典 / 装应用 / 书籍工具 / 笔记导出，2026-12-13）

- `./build.sh test`：`CoreTest: 459 passed, 0 failed`（新增 232 项：路径 / 文件名、体检判断（版本新旧、离线、升级包、占位文件、空间阈值、Wi-Fi 无根目录、Mini）、空间分类、
  My Clippings.txt 中英文解析 / 去重 / 笔记挂到标注 / Markdown、编码识别（UTF-8、截断的 UTF-8、GBK、GB18030 四字节字、Big5、UTF-16LE/BE 有无 BOM）与转码、
  StarDict .ifo 解析 / 分组 / 缺文件 / idx 大小校验、裁切和留白矩形、采样、灰度 / 提亮 / 对比、PNG 用 ImageIO 读回逐像素核对、备份分类 / 白名单 / manifest 读写、重复书和排序）。
- `./build.sh`：编译、v1+v2 签名（同一把 key）、zipalign 通过，`jar verified`；`aapt dump badging`：versionCode 3 / versionName 0.3.0，minSdk 21 / targetSdk 33。
  `out/VeraDroid-Manager.apk` sha256 `ab81aa9ae8ca61269469e105f18be9cd528ca0f41d481c916520faa5e3c425cb`（约 177 KB）。
- 没验证（没有真机 / 真手机，这次也没装进模拟器截图）：8 个新页面的界面；MTP / U 盘按路径读写（建多级文件夹、覆盖、删文件夹）、Kindle 的 MTP 列不列 `.vdsync`；
  `system/veradroid/data/media/0/VeraDroid/notes` 在各机型 USB 上是否可见（有的机型那里是镜像文件）；Android 10+ MediaStore 存下载目录 / 6–9 的存储权限；
  相册选图解码大图的内存；VeraDroid 自带阅读器是否真的认 `documents/dict/<书名>/`（按规格写的）；Wi-Fi 上传 APK / 字体后 Kindle 端的安装；
  Scribe 3 / Scribe Colorsoft、PW7、KT7 的屏幕分辨率是估计值（可在屏保页手动改）。

## 验证记录（0.2.0，越狱向导，2026-12-13）

- `./build.sh test`：`CoreTest: 227 passed, 0 failed`（新增 69 项：固件解析、区间、方法选择表、占位大小、.bin 清单、越狱痕迹 / 重启后判断、下载内容检查）。
- `./build.sh`：编译、v1+v2 签名、zipalign 通过；`out/VeraDroid-Manager.apk` sha256 `67b5b7bc76982350e39e47f8eba8b06f89209884c50318892f1aa3596a13dfe1`（约 108 KB）。
- 没验证：界面没在手机 / 模拟器上跑过（这次没装进模拟器截图），数据线 MTP / U 盘的根目录列表、删文件夹、写大文件、稀疏文件经 `sendObject` 发送都没在真机上跑过。

## 验证记录


### 1. 单元测试（`./build.sh test`）

`CoreTest: 158 passed, 0 failed`。官网 4 个真实 zip 都找到了对应脚本，书库显示名分别为：
「VeraDroid 安装（在线）」「VeraDroid 更新」「VeraDroid 安装（在线，实验机型）」「VeraDroid 安装（在线，老机型）」「VeraDroid Mini 安装」。

### 2. Wi-Fi 接口集成测试（`./build.sh probe <host> <port> <PIN> <错PIN>`）

**22 项通过，0 失败**。覆盖：
- 服务识别（未登录 401 `login:true`）、空端口返回“不是”、/24 网段地址计算
- PIN 登录拿到 `vdt` 会话；保存的会话可直接复用；错会话 401；错 PIN 401（中文原因）
- `/api/state`（token / name / free / locked）、`/api/overview`（机型 pw5、VeraDroid 2.10.99、前光 18/24）
- 上传到 Kindle 书库（`to=kindle`）→ `/api/files` 能看到且大小一致 → `/api/fs/get?root=kindle` 下载回来内容一致 → `/api/delete` 删除 → 列表里没了
- 上传 `.sh` 被拒（“不支持上传脚本文件”）
- `/api/apps`、`/api/screenshot`（PNG 约 100 KB）、`/api/log`、`/api/diag/result`、`/api/sys/settings`、`/api/sys/light`（设回原值）
- `/api/sync/progress` 尚未实现时，App 给出“还不支持 Wi-Fi 同步进度，请用数据线”的中文提示

没在探测里跑的：`/api/sys/restart`、`/api/sys/exit`、`/api/uninstall`、`/api/diag/upload`（会改变 Kindle 状态或往外发数据，只做了代码层面对接）。

### 3. 把 App 装进模拟器里的 VeraDroid（Android 7.1.1）跑界面

`pm install -r` 成功；预先写入 Wi-Fi 会话（`shared_prefs/conn.xml`），逐页截屏查看：
- **首页**：显示“已连接 Kindle · Wi-Fi · 127.0.0.1 · pw5 · 剩余 1.35 GB”和 6 个入口。
  - 发现并修复：系统没有 USB 主机服务时 `UsbManager.getDeviceList()` 抛空指针，App 一打开就闪退 → `Conn` 里所有 USB 调用都包了保护。
  - 发现并修复：“✓ ● ○ → •”这几个符号在部分系统字体里显示成方块 → 换成文字（“已选”、“›”、“·”）。
- **Kindle 管理**：概况（机型、固件、VeraDroid、Android、电量、存储）和亮度条数据正确。
- **传书**：列出 Kindle 书库里 25 本书，“拉到手机读 / 删除”按钮正常。
- **阅读进度**：Kindle 端没有 Wi-Fi 同步接口时显示中文提示，不崩。
- **一键安装**：Wi-Fi 连接时提示“请先用数据线把 Kindle 连到手机”，9 个机型列表正常。
- **手机书架 + 阅读器**：打开 EPUB，分页排版正常；点右侧翻到下一页（进度 0% → 6.1%）；点中间弹出菜单（进度条、字小/字大、目录、同步回 Kindle、关闭）。
- **完整管理网页**（WebView）：会话 Cookie 注入成功，直接进入 Kindle 管理网页的概览页，不用再输 PIN。

### 4. 没有验证的部分

见上文“已验证 / 未验证”。重点：数据线（MTP / U 盘 / USB 授权）和进度同步回写都**没有在真机上测过**；Wi-Fi 进度同步要等 Kindle 端加上 `/api/sync/progress` 和 `/api/sync/inbox`。

### APK

- 本机：`tools/phone-manager/out/VeraDroid-Manager.apk`
- sha256：`73acaa7d1478933bef00b4dd4f730d80870bc220f51c312e815a731623acd26a`（versionName 0.1.0，约 85 KB，v1+v2 签名）
