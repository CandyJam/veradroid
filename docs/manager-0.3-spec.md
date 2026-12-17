# 管理工具 0.3 新功能（电脑助手 / 手机助手共用的规格）

所有界面文字用简体中文，口语、简短。每个会写入 / 删除 Kindle 的操作先列出要动的文件并确认。
Kindle 通过 USB 看到的根目录 = /mnt/us。下面路径都相对这个根目录。

已确认的 Kindle 端路径（来自 host/pw6/boot/lib/*.sh 和 VeraHome 源码，若有疑问去仓库里查证）：
- veradroid/                 VeraDroid 程序目录（有它 = 装了完整版；veradroid-mini/ = Mini）
- veradroid/apps/*.apk       下次启动 VeraDroid 时自动装进系统，装好即删（afterboot.sh）
- veradroid/screensaver/     VeraDroid 屏保图片（saver.sh；PNG/JPG）
- veradroid/fonts/           绑定为 Android 的 /sdcard/Fonts（应用里选字体、系统字体）
- veradroid/backup/user-backup-YYYYMMDD-HHMMSS.tgz   VeraDroid 自己做的设置备份（backup.sh）
- documents/                 书库；documents/dict/ = 自带阅读器的 StarDict 词典（每本 .ifo + .idx + .dict 或 .dict.dz，可一层子文件夹）
- documents/My Clippings.txt Kindle 原生标注
- KindleLibrary/.vdsync/progress.json  在 Android 里的路径；在 USB 上就是 documents/.vdsync/progress.json（进度同步，已有功能）
- fonts/                     Kindle 原生阅读器的自定义字体目录（越狱后的常见用法，放 TTF/OTF）
- system/version.txt         固件信息（已有代码读它）
- 根目录 *.bin / update.bin.tmp.partial = 系统自动升级包（会把越狱堵死）

## 功能

1. 体检（首页一个“体检”按钮 / 页面）：剩余空间、固件、型号、VeraDroid 版本对比网站最新版
   （https://veradroid.wenjin.jp/static/bootstrap-pw6.json / bootstrap-k49.json / bootstrap-legacy.json 的 "version"，按已有 models.js 判断哪条线）、
   根目录有没有升级包（一键删）、有没有越狱占位文件残留（一键删）、空间占用分类（documents 书 / veradroid 程序 / system 下 VeraDroid 数据 / veradroid/backup 备份 / 其他），
   每项给“正常 / 建议处理”和一句话说明。
2. 备份与恢复：勾选 书（documents 里的书文件）/ 标注（My Clippings.txt）/ 阅读进度（documents/.vdsync）/ VeraDroid 设置备份（veradroid/backup/*.tgz）/ 屏保 / 字体 / 词典，
   打包成一个 zip 存到电脑（手机端存到手机下载目录），带 manifest.json；恢复时读 zip，列出内容，勾选后写回，同名文件问“跳过 / 覆盖”。
3. 屏保制作：选几张图片 → 按机型分辨率自动裁切（居中铺满，可选完整显示加白边）→ 转 8 位灰度 → 可选提亮 / 加对比 → PNG 写进 veradroid/screensaver/；
   列出 / 删除已有屏保，显示缩略图。分辨率用 models.js 里已有的机型数据（没有就按 1072x1448 / 1236x1648 / 1264x1680 常见值并让用户选）。
4. 字体：列出 veradroid/fonts 和 fonts/ 里的字体；添加 TTF/OTF/TTC（选“给 VeraDroid 应用用”还是“给 Kindle 原生阅读器用”）；删除。
5. 词典：添加 StarDict 词典（接受文件夹、.zip；电脑端再支持 .tar.gz/.tar.bz2/.tgz），校验同名 .ifo/.idx/.dict(.dz) 齐全、读出 bookname 和词条数，放到 documents/dict/<书名>/；列出、删除。
6. 应用（数据线）：把 APK 放进 veradroid/apps/（下次启动 VeraDroid 自动安装），列出排队中的 APK、可取消；Wi-Fi 已连接时照原有的无线管理接口直接装（如果已有接口支持）。
7. 书籍工具：
   - TXT 乱码修复：传书或在书库里选 TXT，自动识别 GBK / GB18030 / Big5 / UTF-16 并转成 UTF-8（先备份原文件为 .orig 或让用户确认覆盖）；
   - 重复书查找（同名不同格式、同大小同哈希）并批量删除；
   - 书库列表按大小 / 格式 / 时间排序，批量删除。
8. 笔记导出：My Clippings.txt 解析成每本书一个 Markdown（书名、作者、位置、时间、标注 / 笔记），导出到电脑 / 手机；
   VeraDroid 自带阅读器的笔记若能在 USB 上找到（system/veradroid/data/media/0/VeraDroid/notes/*.md，先在源码里确认路径），一起导出。

## 要求
- 不碰仓库外的东西，不推送、不提交、不发布。测试：给纯逻辑（体检判断、Clippings 解析、编码识别、词典校验、裁切尺寸计算、备份 manifest）写单元测试。
- 不写死网络依赖：离线时体检只是“查不到最新版”。
- 首页 / 侧栏要把这些功能清楚地组织起来（例如分组：开始 / 书与阅读 / 个性化 / 维护），别让首页变乱。
