#!/bin/sh
# 顶部留白（R15，反馈 #388）：“应用优化”里的 TOPGAP（dp）→ 这个应用在前台时宿主用 overscan 让出屏幕顶上一截，切走一定复原。
# host/*/boot/lib/appprof.sh 的 appprof_topgap_*，IWindowManager（service call window）、wm、容器都是假的。
cd "$(dirname "$0")/.." || exit 2
fail() { echo "FAIL: $*"; exit 1; }
for h in pw6 k49 legacy; do
    a=host/$h/boot/lib/appprof.sh
    sh -n $a || fail "syntax $a"
    cmp -s host/pw6/boot/lib/appprof.sh $a || fail "$a differs from host/pw6"
    # 冻结前（watchdog.sh do_exit）只调 appprof_density_reset、停止后（stop.sh）和开机前只调 appprof_density_scrub / _boot：留白要挂在它们里面
    grep -q 'appprof_density_reset' host/$h/boot/lib/watchdog.sh || fail "$h watchdog.sh no longer resets before freezing"
    grep -q 'appprof_density_scrub' host/$h/boot/stop.sh || fail "$h stop.sh no longer scrubs"
    grep -q 'appprof_density_boot' host/$h/boot/veradroid.sh || fail "$h veradroid.sh no longer scrubs before boot"
done
grep -q '^appprof_density_reset() {.*appprof_topgap_reset' host/pw6/boot/lib/appprof.sh || fail "appprof_density_reset does not reset the top gap"
sed -n '/^appprof_density_scrub() {/,/^}/p' host/pw6/boot/lib/appprof.sh | grep -q appprof_topgap_scrub || fail "appprof_density_scrub does not scrub the top gap"
# 桌面：ctl/topgap 盖白条、“应用优化”页上有这一项
J=android/packages/VeraHome/src/com/veradroid/home
grep -q '"topgap".equals(name)' $J/HostService.java || fail "HostService does not handle ctl/topgap"
grep -q 'TopGap.sync(HostService.this)' $J/HostService.java || fail "HostService does not restore the mask after a restart"
grep -q 'FLAG_LAYOUT_IN_OVERSCAN' $J/TopGap.java || fail "TopGap mask must draw inside the overscan strip"
grep -q 'FLAG_NOT_TOUCHABLE' $J/TopGap.java || fail "TopGap mask must not take touches"
grep -q '"TOPGAP".equals(k.key)' $J/AppDisplayActivity.java || fail "TOPGAP not on the simple-mode app page"
grep -q 'k.key.equals("TOPGAP")' $J/AppDisplayActivity.java || fail "TOPGAP not in the expert layout group"

T=$(mktemp -d) || exit 2
trap 'rm -rf "$T"' EXIT
mkdir -p $T/vd/boot $T/sys/data/system $T/w/kfb/ctl
cp host/pw6/boot/appprofiles.conf $T/vd/boot/
run() { VD=$T/vd SYS=$T/sys W=$T/w X=$T/w/kfb R=$T/r sh -c '
    t() { :; }; settings_load() { :; }
    alive() { [ -f "$1" ] && kill -0 "$(cat "$1")" 2>/dev/null; }
    . host/pw6/boot/lib/appprof.sh
    # 假的 IWindowManager：10 = 初始密度 300；15 = setOverscan（REFUSE15=1 时回一个异常码）；Android 没在跑：DOWN=1
    appprof_wm() { [ -f $W/down ] && return 1; echo "WM $*" >> $W/wm.log
        case "$1" in 10) echo "Result: Parcel(00000000 0000012c   '"'"'....'"'"')" ;;
                     15) if [ -f $W/refuse15 ]; then echo "Result: Parcel(fffffffc 00000000   '"'"'....'"'"')"; else echo "Result: Parcel(00000000    '"'"'....'"'"')"; fi ;;
                     *) echo "Result: Parcel(00000000    '"'"'....'"'"')" ;; esac; }
    vd_in() { echo fakein; }; vd_timeout() { shift; echo "$*" >> $W/wmcmd.log; }
    os() { grep "^WM 15 " $W/wm.log 2>/dev/null | tail -n 1 | sed "s/^WM 15 i32 0 i32 0 i32 \([0-9]*\) i32 0 i32 0$/\1/"; }
    n15() { grep -c "^WM 15 " $W/wm.log 2>/dev/null || echo 0; }
    cur() { cat $W/topgap.cur 2>/dev/null || echo none; }
    mask() { cat $X/ctl/topgap 2>/dev/null || echo none; }
    '"$1"; }

# 没有任何应用设过：不碰 IWindowManager，也没有 topgap.any
out=$(run '
    appprof_init
    echo "K $(cut -d"|" -f1 $X/appknobs.d/topgap)"
    appprof_fg com.tencent.weread.eink; appprof_fg home; appprof_fg org.mozilla.firefox
    echo "A $(n15) $([ -f $W/topgap.any ] && echo any || echo none)"
    appprof_set "com.tencent.weread.eink|TOPGAP=24"; echo "B $([ -f $W/topgap.any ] && echo any || echo none) $(grep "^com.tencent.weread.eink " $SYS/settings.apps)"
    appprof_fg com.tencent.weread.eink; echo "C $(n15) $(os) $(cur) $(mask)"
    appprof_fg com.tencent.weread.eink; echo "D $(n15)"                               # same package, same value: no call
    grep -q TOPGAP $SYS/settings.app 2>/dev/null && echo "E leaked" || echo "E clean"  # not a display-bridge key
    appprof_fg home; echo "F $(n15) $(os) $(cur) $(mask)"
    appprof_fg com.tencent.weread.eink; appprof_fg org.mozilla.firefox; echo "G $(n15) $(os) $(cur)"   # other app: restored
    appprof_fg com.tencent.weread.eink; appprof_density_reset; appprof_density_reset; echo "H $(n15) $(os) $(cur) $(mask)"   # freeze
    appprof_fg com.tencent.weread.eink; echo "I $(n15) $(os) $(cur)"                  # thaw into the same app: back
    : > $W/down; appprof_fg home; echo "J $(n15) $(cur)"; rm -f $W/down                 # Android not running: state kept
    appprof_fg home; echo "L $(n15) $(cur)"
    appprof_set "com.tencent.weread.eink|TOPGAP=9999;KFB_FLASH=3"; echo "M $(grep "^com.tencent.weread.eink " $SYS/settings.apps)"
    appprof_set "*|"; echo "N $([ -f $W/topgap.any ] && echo any || echo none)"
')
expect() { printf '%s\n' "$out" | grep -qxF "$1" || fail "expected '$1' in:
$out"; }
expect "K TOPGAP"
expect "A 0 none"
expect "B any com.tencent.weread.eink TOPGAP=24"
expect "C 1 45 45 45"          # 24 dp at 300 dpi = 45 px
expect "D 1"
expect "E clean"
expect "F 2 0 none 0"
expect "G 4 0 none"
expect "H 6 0 none 0"
expect "I 7 45 45"
expect "J 7 45"
expect "L 8 none"
expect "M com.tencent.weread.eink KFB_FLASH=3"

# service call 15 不认：改用 wm overscan（前台切换放后台，冻结前同步）
rm -rf $T/w; mkdir -p $T/w/kfb/ctl
out=$(run '
    appprof_init; appprof_set "com.tencent.weread.eink|TOPGAP=16"; : > $W/refuse15
    appprof_fg com.tencent.weread.eink; wait
    echo "W1 $([ -f $W/topgap.wm ] && echo wm) $(cur) $(tail -n 1 $W/wmcmd.log)"
    appprof_density_reset; echo "W2 $(cur) $(tail -n 1 $W/wmcmd.log) $(mask)"
    n=$(n15); appprof_fg com.tencent.weread.eink; wait; echo "W3 $(( $(n15) - n )) $(tail -n 1 $W/wmcmd.log)"
')
expect "W1 wm 30 fakein /system/bin/wm overscan 0,30,0,0"
expect "W2 none fakein /system/bin/wm overscan reset 0"
expect "W3 0 fakein /system/bin/wm overscan 0,30,0,0"

# 停止后 / 开机前：display_settings.xml 里的 overscanTop 抹掉，底边（导航栏老办法的）不动
printf '%s\n' '<?xml version='"'"'1.0'"'"' encoding='"'"'utf-8'"'"' standalone='"'"'yes'"'"' ?>' '<display-settings>' '<display name="Built-in Screen" overscanTop="45" overscanBottom="30" />' '</display-settings>' > $T/sys/data/system/display_settings.xml
echo 45 > $T/w/topgap.cur
out=$(run 'appprof_density_scrub; echo "S $(grep -c overscanTop $SYS/data/system/display_settings.xml) $(grep -c "overscanBottom=\"30\"" $SYS/data/system/display_settings.xml) $(cur)"')
expect "S 0 1 none"
echo "topgap: ok"
