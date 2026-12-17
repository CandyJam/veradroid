#!/bin/sh
# KUAL 菜单“停止 VeraDroid（回到 Kindle）”：Android 开机卡住 / 没反应时的出口，不依赖 Android 在不在响应。
# 完整停掉 VeraDroid（boot/stop.sh：结束还在启动的 veradroid.sh、容器、显示桥、触摸前端，卸载系统盘，恢复 Kindle 界面）。
# 不删任何东西：应用、应用数据、书、备份都原样。不联网，不重启 Kindle。
PATH=/usr/bin:/bin:/usr/sbin:/sbin:$PATH; export PATH
trap '' PIPE HUP
VD=/mnt/base-us/veradroid
say() {
    ft=; for c in /usr/java/lib/fonts/STHeitiMedium.ttf /usr/java/lib/fonts/STSongMedium.ttf /usr/java/lib/fonts/MYingHeiSMedium.ttf; do [ -f "$c" ] && ft=$c && break; done
    if [ -n "$ft" ]; then
        for fb in "$(command -v fbink 2>/dev/null)" $VD/bin/fbink /var/local/kmc/bin/fbink /mnt/us/libkh/bin/fbink /mnt/us/koreader/fbink; do
            [ -n "$fb" ] && [ -x "$fb" ] && "$fb" -e >/dev/null 2>&1 || continue
            fe=$("$fb" -q -c -t regular="$ft",px=26,top=60,left=30,right=30 "$1
$2" 2>&1 >/dev/null) || continue
            case "$fe" in *Unidentified*|*SEND_UPDATE*|*rror*|*ailed*) continue ;; esac
            return 0
        done
    fi
    eips 1 2 "$3                              " >/dev/null 2>&1 || true
}
log() { mkdir -p $VD/logs 2>/dev/null && echo "[$(date '+%F %T')] KUAL stop: $1" >> $VD/logs/start.log 2>/dev/null || true; }
if [ "$(id -u 2>/dev/null)" != 0 ]; then
    # 先找真能给 root 的 su（su -c 'id -u' 得 0），再 exec 过去只跑一次（以前脚本自己失败也会换下一个 su 再跑一遍）；VD_KUAL_SU 防止 su 给的不是 root 时来回套
    SELF=$0; case "$SELF" in /*) ;; *) SELF="$(pwd)/$SELF" ;; esac
    [ -n "${VD_KUAL_SU:-}" ] || for su in /var/local/mkk/su /var/local/kmc/bin/su /var/local/kmc/kindlehf/bin/su /usr/bin/su /bin/su; do
        [ -x "$su" ] || continue
        [ "$("$su" -c 'id -u' </dev/null 2>/dev/null)" = 0 ] || continue
        exec "$su" -c "VD_KUAL_SU=1 sh '$SELF'" </dev/null
    done
    say "VeraDroid：需要 root 权限" "请确认越狱已生效。" "VeraDroid: root needed"; sleep 6; exit 1
fi
[ -f $VD/boot/stop.sh ] || { say "没找到 VeraDroid 程序（veradroid/boot/stop.sh）" "没有装 VeraDroid，或已经卸载。" "VeraDroid not installed"; sleep 6; exit 1; }
log "tapped"
say "正在停止 VeraDroid，回到 Kindle…" "不会删任何东西。" "Stopping VeraDroid..."
cd /
if command -v setsid >/dev/null 2>&1; then
    setsid sh -c "VD_STOP_REASON='KUAL stop' sh $VD/boot/stop.sh >/tmp/veradroid-stop.log 2>&1" </dev/null >/dev/null 2>&1 &
else
    ( VD_STOP_REASON='KUAL stop' sh $VD/boot/stop.sh >/tmp/veradroid-stop.log 2>&1 ) </dev/null >/dev/null 2>&1 &
fi
exit 0
