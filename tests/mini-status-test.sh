#!/bin/sh
# Corner Wi-Fi / battery icons (MiniStatusService, default OFF): JVM test of the redraw logic + static checks that keep it quiet on e-ink.
cd "$(dirname "$0")/.." || exit 2
S=android/packages/VeraHome/src/com/veradroid/home
fail=0
if command -v javac >/dev/null 2>&1 && javac -version >/dev/null 2>&1 && java -version >/dev/null 2>&1; then
T=${TMPDIR:-/tmp}/vd-mini.$$; mkdir -p $T/com/veradroid/home $T/out
cp $S/MiniLogic.java $T/com/veradroid/home/
cat > $T/com/veradroid/home/MiniTest.java <<'JEOF'
package com.veradroid.home;
public class MiniTest {
    static int fails;
    static void eq(String n, Object a, Object b) { if (!a.equals(b)) { System.out.println("FAIL " + n + ": " + a + " != " + b); fails++; } }
    public static void main(String[] x) {
        eq("97", MiniLogic.battStep(97), 97); eq("95", MiniLogic.battStep(95), 95); eq("94", MiniLogic.battStep(94), 94);
        eq("100", MiniLogic.battStep(100), 100); eq("4", MiniLogic.battStep(4), 4); eq("0", MiniLogic.battStep(0), 0); eq("unknown", MiniLogic.battStep(-1), -1); eq("over", MiniLogic.battStep(180), 100);
        eq("wifi off", MiniLogic.wifiState("0", "10.0.0.5"), MiniLogic.WIFI_OFF);
        eq("wifi on no ip", MiniLogic.wifiState("1", ""), MiniLogic.WIFI_NOLINK); eq("wifi null ip", MiniLogic.wifiState("1", null), MiniLogic.WIFI_NOLINK);
        eq("wifi on ip", MiniLogic.wifiState("1", "203.0.113.9"), MiniLogic.WIFI_LINK); eq("wifi missing key", MiniLogic.wifiState(null, "203.0.113.9"), MiniLogic.WIFI_LINK);
        // every 1% battery change redraws (it must match what the Kindle shows, #275); same value, no redraw
        String a = MiniLogic.signature(2, 96, false, -1, 0);
        eq("1% redraw", MiniLogic.changed(a, MiniLogic.signature(2, 95, false, -1, 0)), true);
        eq("same no redraw", MiniLogic.changed(a, MiniLogic.signature(2, 96, false, -1, 0)), false);
        eq("scale default", MiniLogic.scale(1), 1f); eq("scale clamp", MiniLogic.scale(9), 1f); eq("size labels", MiniLogic.SIZE_LABELS.length, MiniLogic.SIZE_SCALE.length);
        eq("97 -> 94 redraw", MiniLogic.changed(MiniLogic.signature(2, 97, false, -1, 0), MiniLogic.signature(2, 94, false, -1, 0)), true);
        eq("wifi redraw", MiniLogic.changed(a, MiniLogic.signature(0, 96, false, -1, 0)), true);
        eq("charging redraw", MiniLogic.changed(a, MiniLogic.signature(2, 96, true, -1, 0)), true);
        eq("clock off: minute ignored", MiniLogic.clockMinute(false, 10, 31), -1);
        eq("clock minute redraw", MiniLogic.changed(MiniLogic.signature(2, 96, false, 631, 0), MiniLogic.signature(2, 96, false, 632, 0)), true);
        eq("first draw", MiniLogic.changed(null, a), true);
        eq("pos clamp", MiniLogic.clampPos(9), MiniLogic.TOP_RIGHT); eq("pos clamp neg", MiniLogic.clampPos(-2), MiniLogic.TOP_RIGHT);
        eq("TR right", MiniLogic.right(0), true); eq("TL left", MiniLogic.right(1), false); eq("BR bottom", MiniLogic.top(2), false); eq("BL bottom left", MiniLogic.right(3) || MiniLogic.top(3), false);
        eq("text", MiniLogic.battText(77, false), "77%"); eq("text charging", MiniLogic.battText(77, true), "77%+"); eq("text unknown", MiniLogic.battText(-1, false), "");
        eq("labels", MiniLogic.POS_LABELS.length, 4);
        if (fails == 0) System.out.println("mini logic: ok");
        System.exit(fails == 0 ? 0 : 1);
    }
}
JEOF
javac -d $T/out $T/com/veradroid/home/MiniLogic.java $T/com/veradroid/home/MiniTest.java || { rm -rf $T; exit 1; }
java -cp $T/out com.veradroid.home.MiniTest || fail=1
rm -rf $T
else echo "mini-status: no working JDK here, JVM part skipped (run it where a full JDK is installed)"; fi
need()   { grep -qE "$2" "$1" || { echo "FAIL $(basename "$1"): $3"; fail=1; }; }
forbid() { grep -qE "$2" "$1" && { echo "FAIL $(basename "$1"): $3"; fail=1; } || true; }
# default OFF, setting rows exist
need   $S/MiniStatusService.java 'getBoolean\(KEY_ON, false\)' 'must default to off'
need   $S/HomeActivity.java 'MiniStatusService\.KEY_ON, false\)' 'settings row (default off)'
need   $S/HomeActivity.java 'MiniStatusService\.KEY_POS' 'position setting'
need   $S/HomeActivity.java 'MiniStatusService\.sync\(this, true\)' 'not started / stopped at home start'
need   android/packages/VeraHome/AndroidManifest.xml 'name="\.MiniStatusService"' 'service not in the manifest'
# quiet on e-ink: no polling, no animation, no timers in the service
# the only timer allowed is the minute tick, and only while the clock is shown (if (clockReceiver) handler.postDelayed ...)
grep -E 'postDelayed|Timer\b|scheduleAtFixedRate|AlarmManager|ValueAnimator|ObjectAnimator|startAnimation|Thread\.sleep' $S/MiniStatusService.java | grep -vq 'if (clockReceiver) handler\.postDelayed' && { echo "FAIL MiniStatusService.java: the strip must not poll or animate"; fail=1; }
need   $S/MiniStatusService.java 'MiniLogic\.changed\(lastSig, sig\)' 'redraw must be skipped when the signature did not change'
need   $S/MiniStatusService.java 'ACTION_BATTERY_CHANGED' 'battery by broadcast'
need   $S/MiniStatusService.java 'CtlWatch\.add\(ctl\)' 'Wi-Fi state by the host status file (inotify)'
need   $S/MiniStatusService.java 'ACTION_TIME_TICK' 'minute broadcast (only registered when the clock is on)'
awk '/boolean wantClock/{f=1} f&&/ACTION_TIME_TICK/{ok=1} END{exit !ok}' $S/MiniStatusService.java || { echo "FAIL MiniStatusService: ACTION_TIME_TICK must sit behind wantClock"; fail=1; }
# touches: only the Wi-Fi icon takes them; the text window passes everything through
need   $S/MiniStatusService.java 'FLAG_NOT_TOUCHABLE' 'info window must not steal touches'
need   $S/MiniStatusService.java 'passThrough, String title|boolean passThrough' 'pass-through flag'
need   $S/MiniStatusService.java 'int infoW = px\(withClock \? [0-9]+ : 52\)' 'text window has a fixed width (scaled by the size setting)'
need   $S/MiniStatusService.java 'tp = lp\(infoW, h, grav, edge \+ iconW, edge, true' 'text window is the fixed-size pass-through one'
need   $S/MiniStatusService.java 'if \(frame\) c\.drawRect' 'frame can be turned off (#275)'
need   $S/HomeActivity.java 'MiniStatusService\.KEY_SIZE' 'size setting row (#275)'
need   $S/MiniStatusService.java 'HostLink\.cmd\("wifi " \+ next\)' 'toggle uses the same host command as the pull-down panel'
# hidden while our own pages / lock are up; not drawn while the full status bar is on
need   $S/MiniStatusService.java 'StatusBarService\.suppressedNow\(\)' 'shares the status bar suppression'
need   $S/MiniStatusService.java 'getBoolean\("statusbar", false\)' 'must not draw next to the full status bar'
need   $S/StatusBarService.java 'MiniStatusService\.sync\(c\)' 'refresh() does not sync the strip'
need   $S/HostService.java 'MiniStatusService\.onForeground' 'foreground change does not ask for the Wi-Fi state'
[ $fail = 0 ] && echo "mini-status: ok"
exit $fail
