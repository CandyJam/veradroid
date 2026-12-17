#!/bin/sh
# 2026-12-17 审查：从 Android 设置 / 面板卸载时，boot/uninstall.sh 是命令监听（veradroid.sh 的子 shell）起的。
# 它开头按 ps 找 boot/veradroid.sh 并 kill_tree；BusyBox 的 pgrep -P 不排除祖先，以前递归会走到监听进程和卸载脚本自己，
# `kill $$` 把卸载停掉，什么都没卸。现在：kill_tree 跳过自己和祖先；cmd.sh 两次 fork 起卸载脚本，没有 setsid 也能起。
cd "$(dirname "$0")/.." || exit 2
fail=0; F() { echo "FAIL $*"; fail=1; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
P=$T/proc; for i in 1 50 60 70 80; do mkdir -p "$P/$i"; done
echo "1 (init) S 0" > "$P/1/stat"; echo "50 (sh) S 1" > "$P/50/stat"; echo "60 (sh) S 50" > "$P/60/stat"
echo "70 (sh) S 60" > "$P/70/stat"; echo "80 (sleep) S 50" > "$P/80/stat"
# 50 = veradroid.sh，60 = 命令监听，70 = 卸载脚本自己，80 = veradroid.sh 的另一个子进程
printf '#!/bin/sh\ncase "$2" in 50) echo 60; echo 80 ;; 60) echo 70 ;; esac\n' > "$T/pgrep"; chmod +x "$T/pgrep"
for v in pw6 k49 legacy; do
    awk '/^UN_ANC=" "; _ua=\$\$/,/^}$/' host/$v/boot/uninstall.sh | sed -e "s#/proc/#$P/#g" -e 's/\$\$/70/g' -e "s#pgrep -P#$T/pgrep -P#" > "$T/kt.sh"
    grep -q 'kill_tree()' "$T/kt.sh" || { F "$v: could not extract kill_tree"; continue; }
    o=$(sh -c ". '$T/kt.sh'; kill() { echo \"kill \$1\"; }; kill_tree 50" 2>&1)
    [ "$o" = "kill 80" ] || F "$v: kill_tree must skip itself and its ancestors (got: $(echo $o))"
    grep -q '( ( cd / && exec setsid sh /tmp/vd-uninstall.sh ) & )' host/$v/boot/lib/cmd.sh || F "$v: cmd.sh must double-fork the uninstaller"
    grep -q "exec sh /tmp/vd-uninstall.sh ) & )" host/$v/boot/lib/cmd.sh || F "$v: cmd.sh needs a no-setsid fallback"
done
[ "$fail" = 0 ] && echo "PASS uninstall-self-kill-test"
exit $fail
