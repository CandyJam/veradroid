#!/bin/sh
# KUAL 菜单“卸载 VeraDroid”：Android 起不来（开机卡住）时也能卸载，不用先进 Android、不用 USB 拷文件。
# 和书库入口 veradroid/VeraDroid-Uninstall.sh 是同一个流程（先说明，10 秒后、2 分钟内再点一次才卸；Kindle 的书和设置不动，
# Android 里的书留在 veradroid/backup/media-keep）。卸载脚本自己会先结束还在启动的 Android，不等它。
PATH=/usr/bin:/bin:/usr/sbin:/sbin:$PATH; export PATH
trap '' PIPE HUP
VD=/mnt/base-us/veradroid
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
if [ -f $VD/VeraDroid-Uninstall.sh ]; then
    cd / && exec sh $VD/VeraDroid-Uninstall.sh
fi
mkdir -p $VD/logs 2>/dev/null; echo "[$(date '+%F %T')] KUAL uninstall: no $VD/VeraDroid-Uninstall.sh" >> $VD/logs/start.log 2>/dev/null
eips -c >/dev/null 2>&1; eips 1 2 "VeraDroid is not installed (or already removed)." >/dev/null 2>&1; sleep 6
exit 0
