#!/usr/bin/env python3
"""重新打两个 KUAL 插件包（可重复：固定时间戳、固定顺序、固定权限，同样的源文件打出一模一样的 zip）。

  cloud/static/veradroid-kual.zip          <- host/k49/kual（pw6 / legacy 的同名目录内容相同，publish-static.sh 会逐个文件核对）
  cloud/static/veradroid-manager-kual.zip  <- host/manager/kual/veradroid-manager + host/manager/veradroid-manager.sh

用法：python3 tools/kual/build-kual-zips.py [--check]
  --check：只核对仓库里的 zip 和源文件是否一致（tests/kual-zip-test.sh 用），不一致时退出码 1。
2026-12-17：veradroid-kual.zip 一直停在 11-29，缺“回到上一版”（rollback.sh）、菜单是旧的；
线上的 veradroid-manager-kual.zip 以前是手工打包的，仓库里没有，也没人知道怎么重打。
"""
import io, os, sys, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
STAMP = (2026, 12, 17, 12, 0, 0)

def entries_vd():
    src = os.path.join(ROOT, 'host/k49/kual')
    out = [('extensions/', None), ('extensions/VeraDroid/', None)]
    for n in sorted(os.listdir(src)):
        out.append(('extensions/VeraDroid/' + n, os.path.join(src, n)))
    return out

def entries_mgr():
    k = os.path.join(ROOT, 'host/manager/kual/veradroid-manager')
    # 解压到 Kindle 的 extensions/ 下（和线上这份的目录结构一样：顶层就是 veradroid-manager/）
    return [
        ('veradroid-manager/', None),
        ('veradroid-manager/bin/', None),
        ('veradroid-manager/bin/veradroid-manager.sh', os.path.join(k, 'bin/veradroid-manager.sh')),
        ('veradroid-manager/config.xml', os.path.join(k, 'config.xml')),
        ('veradroid-manager/menu.json', os.path.join(k, 'menu.json')),
        ('veradroid-manager/veradroid-manager.sh', os.path.join(ROOT, 'host/manager/veradroid-manager.sh')),
    ]

def build(entries):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, 'w') as z:
        for name, path in entries:
            zi = zipfile.ZipInfo(name, STAMP)
            zi.create_system = 3
            if path is None:
                zi.external_attr = (0o40755 << 16) | 0x10
                z.writestr(zi, b'')
            else:
                zi.external_attr = (0o100755 if name.endswith('.sh') else 0o100644) << 16
                zi.compress_type = zipfile.ZIP_DEFLATED
                with open(path, 'rb') as f:
                    z.writestr(zi, f.read())
    return buf.getvalue()

def main():
    check = '--check' in sys.argv
    bad = 0
    for out, ents in (('cloud/static/veradroid-kual.zip', entries_vd()),
                      ('cloud/static/veradroid-manager-kual.zip', entries_mgr())):
        data = build(ents)
        p = os.path.join(ROOT, out)
        old = open(p, 'rb').read() if os.path.exists(p) else None
        if check:
            if old is None:
                print('missing', out); bad = 1; continue
            with zipfile.ZipFile(p) as z:
                have = {i.filename: z.read(i) for i in z.infolist() if not i.is_dir()}
            want = {n: open(s, 'rb').read() for n, s in ents if s}
            if have != want:
                diff = sorted(set(have) ^ set(want)) + sorted(n for n in set(have) & set(want) if have[n] != want[n])
                print('stale', out, '->', ', '.join(diff)); bad = 1
            continue
        if old != data:
            open(p, 'wb').write(data)
            print('wrote', out, len(data), 'bytes')
        else:
            print('unchanged', out)
    sys.exit(bad)

main()
