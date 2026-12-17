#!/bin/sh
# KUAL 菜单“回到上一版”：更新后新版起不来 / 有问题时，不用进 Android、不用 SSH 就能换回更新前那一版。
# 只换程序和系统（host / rootfs），书和应用数据不动。旧版只在更新后保留一天（新版正常开机满一天后清掉）；
# 系统盘是镜像的机型（KT5 / KT6 / PW5）更新时放不下两份系统，没有上一版可回。
# 点两次才执行：第一次说明要回到哪个版本，10 秒后、2 分钟内再点一次。真正换回去在 veradroid.sh 启动时（rollback.sh）。
PATH=/usr/bin:/bin:/usr/sbin:/sbin:$PATH; export PATH
trap '' PIPE HUP
VD=/mnt/base-us/veradroid
SYS=/mnt/base-us/system/veradroid
SL=$VD/logs/start.log
if [ "$(id -u 2>/dev/null)" != 0 ]; then
    # 先找真能给 root 的 su（su -c 'id -u' 得 0），再 exec 过去只跑一次（以前脚本自己失败也会换下一个 su 再跑一遍）；VD_KUAL_SU 防止 su 给的不是 root 时来回套
    SELF=$0; case "$SELF" in /*) ;; *) SELF="$(pwd)/$SELF" ;; esac
    [ -n "${VD_KUAL_SU:-}" ] || for su in /var/local/mkk/su /var/local/kmc/bin/su /var/local/kmc/kindlehf/bin/su /usr/bin/su /bin/su; do
        [ -x "$su" ] || continue
        [ "$("$su" -c 'id -u' </dev/null 2>/dev/null)" = 0 ] || continue
        exec "$su" -c "VD_KUAL_SU=1 sh '$SELF'" </dev/null
    done
    eips 1 2 "VeraDroid: root needed (is the jailbreak active?)" >/dev/null 2>&1; sleep 6; exit 1
fi
mkdir -p $VD/logs $VD/state 2>/dev/null
say() { eips -c >/dev/null 2>&1; n=2; for l in "$@"; do eips 1 $n "$l" >/dev/null 2>&1; n=$((n + 2)); done; }
st=
for h in $(ls -dt "$SYS"/host.bak.* 2>/dev/null); do
    s=${h##*/host.bak.}
    case "$s" in ''|*[!0-9A-Za-z._-]*) continue ;; esac
    [ -d "$SYS/rootfs.bak.$s" ] && [ -s "$h/version" ] && { st=$s; break; }
done
cur=$(cat $VD/version 2>/dev/null)
if [ -z "$st" ]; then
    echo "[$(date '+%F %T')] KUAL rollback: no previous version kept" >> $SL 2>/dev/null
    say "VeraDroid: no previous version to go back to." \
        "(It is kept for one day after an update; KT5/KT6/PW5 keep none.)" \
        "Use the offline package of an older version instead."
    sleep 8; exit 0
fi
old=$(cat "$SYS/host.bak.$st/version" 2>/dev/null)
C=/tmp/vd-rollback.confirm
now=$(date +%s); then_=$(cat $C 2>/dev/null | tr -cd '0-9')
if [ -z "$then_" ] || [ $((now - then_)) -lt 10 ] || [ $((now - then_)) -gt 120 ]; then
    echo "$now" > $C
    echo "[$(date '+%F %T')] KUAL rollback: asked ($cur -> $old)" >> $SL 2>/dev/null
    say "VeraDroid: go back from $cur to $old?" \
        "Books and app data stay. Auto update will only notify." \
        "Tap this menu item again in 10 s - 2 min to confirm."
    sleep 8; exit 0
fi
rm -f $C
for l in $VD/state/install.lock; do   # autoupdate.lock 自动更新平时一直拿着，不算
    p=$(cat "$l/pid" "$l" 2>/dev/null | tr -cd '0-9' | head -c 8)
    if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
        say "VeraDroid: an install / update is running." "Try again after it finishes."; sleep 8; exit 0
    fi
done
echo "$st" > $VD/state/rollback.request && sync
echo "[$(date '+%F %T')] KUAL rollback: confirmed ($cur -> $old, $st), restarting" >> $SL 2>/dev/null
say "VeraDroid: going back to $old ..."
# Android 可能开着（冻结在后台）：先停，再启动；启动脚本看到请求会先换回上一版
# 老固件的 busybox 可能没有 setsid（同 start.sh / stop.sh）：以前这里直接失败，请求写下了却没重启，看着像回退了
if command -v setsid >/dev/null 2>&1; then
    cd / && setsid sh -c "sh $VD/boot/stop.sh >/dev/null 2>&1; sh $VD/boot/veradroid.sh" </dev/null >/dev/null 2>&1 &
else
    cd / && ( trap '' HUP; sh $VD/boot/stop.sh >/dev/null 2>&1; sh $VD/boot/veradroid.sh ) </dev/null >/dev/null 2>&1 &
fi
exit 0
