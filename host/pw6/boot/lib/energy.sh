# SPDX-License-Identifier: GPL-3.0-or-later
# 电量统计：
#  - 容器启动时记下电量和时间（$W/bat.start），状态里给出“自 Android 启动以来每小时掉多少电”（batdrain，%/h）；
#    充电或电量回升时重新起算。少于 10 分钟或掉电不到 1 % 时不给（数字没意义）。
#  - $SYS/battery.log：最多每 10 分钟一行“时间 电量 是否充电 状态(run/frozen/saver)”，看门狗顺手写；
#    以后桌面可以据此画按天的耗电、分 Android 前台 / 冻结 / 屏保统计。超过 64 KB 截掉前一半。
bat_level() {
    if [ -r /sys/class/backlight/fp9967-bl0/brightness ]; then
        b=
        for _ps in /sys/class/power_supply/*; do
            [ "$(cat "$_ps/type" 2>/dev/null)" = Battery ] && b=$(cat "$_ps/capacity" 2>/dev/null) && [ -n "$b" ] && break
        done
    else
        b=$(vd_timeout 5 lipc-get-prop com.lab126.powerd battLevel 2>/dev/null)
    fi
    case "$b" in ''|*[!0-9]*)
        b=
        for _ep in /sys/class/power_supply/*; do
            [ "$(cat "$_ep/type" 2>/dev/null)" = Battery ] && [ -r "$_ep/status" ] || continue
            _ec=$(cat "$_ep/capacity" 2>/dev/null)
            case "$_ec" in ''|*[!0-9]*) ;; *) [ "$_ec" -le 100 ] 2>/dev/null && { b=$_ec; break; } ;; esac
        done
        if [ -z "$b" ]; then
            for _ec in $(cat /sys/class/power_supply/*/capacity 2>/dev/null); do
                case "$_ec" in ''|*[!0-9]*) ;; *) [ "$_ec" -le 100 ] 2>/dev/null && { b=$_ec; break; } ;; esac
            done
        fi
        ;;
    esac
    echo "$b"
}
bat_charging() {
    if [ -r /sys/class/backlight/fp9967-bl0/brightness ]; then
        for _ps in /sys/class/power_supply/*; do
            [ "$(cat "$_ps/type" 2>/dev/null)" = Battery ] || continue
            case "$(cat "$_ps/status" 2>/dev/null)" in Charging|Full) return 0 ;; esac
        done
        return 1
    fi
    [ "$(vd_timeout 5 lipc-get-prop com.lab126.powerd isCharging 2>/dev/null)" = 1 ]
}
bat_baseline() { # 起算点：uptime 秒 电量
    b=$(bat_level); case "$b" in ''|*[!0-9]*) return 0 ;; esac
    echo "$(cut -d. -f1 /proc/uptime) $b" > $W/bat.start
}
bat_state() { if [ -f $W/saver_frozen ]; then echo saver; elif [ -f $W/frozen ]; then echo frozen; else echo run; fi; }
# 最近约两天的电量记录给桌面读（容器里 /dev/kfb/battery.log，tmpfs）：桌面按“运行 / 冻结 / 屏保或休眠”分开算耗电（功能清单 R4）
bat_mirror() {
    tail -n 320 $SYS/battery.log > $X/battery.log.tmp 2>/dev/null && chmod 644 $X/battery.log.tmp && mv -f $X/battery.log.tmp $X/battery.log
    rm -f $X/battery.log.tmp 2>/dev/null; return 0
}
bat_log() {
    [ -f $X/battery.log ] || bat_mirror
    now=$(cut -d. -f1 /proc/uptime)
    [ $((now - $(cat $W/bat.logt 2>/dev/null || echo -9999))) -ge 600 ] || return 0
    echo $now > $W/bat.logt
    b=$(bat_level); case "$b" in ''|*[!0-9]*) return 0 ;; esac
    c=0; bat_charging && c=1
    f=$SYS/battery.log
    [ "$( { wc -c < $f; } 2>/dev/null || echo 0)" -gt 65536 ] && { tail -c 32768 $f > $f.tmp 2>/dev/null && mv -f $f.tmp $f; }
    echo "$(date +%s) $b $c $(bat_state)" >> $f
    bat_mirror
    # 充电或者电量回升：起算点重设
    set -- $(cat $W/bat.start 2>/dev/null)
    if [ $c = 1 ] || [ -z "$2" ] || [ "$b" -gt "$2" ]; then bat_baseline; fi
}
bat_status_lines() { # status_write 调用
    b=$(bat_level); set -- $(cat $W/bat.start 2>/dev/null)
    [ -n "$2" ] || return 0
    now=$(cut -d. -f1 /proc/uptime); el=$((now - $1))
    echo "batstart=$2"; echo "batmins=$((el / 60))"
    case "$b" in ''|*[!0-9]*) return 0 ;; esac
    if bat_charging || [ "$b" -gt "$2" ]; then bat_baseline; return 0; fi
    [ $el -ge 600 ] && [ $(($2 - b)) -ge 1 ] && awk -v d=$(($2 - b)) -v s=$el 'BEGIN { printf "batdrain=%.1f\n", d * 3600 / s }'
    return 0
}
