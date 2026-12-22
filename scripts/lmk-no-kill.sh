#!/system/bin/sh
# Disable automatic app killing by Android lmkd on ReichArch devices.
# Raise all victim thresholds to the highest accepted value (1000; 1001 is
# rejected and falls back to defaults), disable aggressive strategies, stop
# lmkd entirely, and keep it stopped with a tiny watchdog if anything starts
# it again. Safe to run repeatedly (pidfile guard).
RP=/data/adb/ksu/bin/resetprop
[ -x "$RP" ] || RP=$(command -v resetprop 2>/dev/null || true)
for key in critical_min_adj kswapd_min_adj direct_reclaim_min_adj \
           after_kill_min_adj medium_min_adj boost_min_adj freeze_min_adj; do
    setprop persist.lmk.$key 1000
    [ -n "$RP" ] && "$RP" ro.lmk.$key 1000
done
for item in use_moto_strategy:false kill_heaviest_task:false \
            kill_heaviest_ordered:false use_minfree_levels:false; do
    key=${item%%:*}
    val=${item##*:}
    setprop persist.lmk.$key "$val"
    [ -n "$RP" ] && "$RP" ro.lmk.$key "$val"
done
setprop lmkd.reinit 1
setprop ctl.stop lmkd
PIDFILE=/data/local/tmp/reich-lmk-guard.pid
if [ ! -f "$PIDFILE" ] || ! kill -0 "$(cat "$PIDFILE" 2>/dev/null)" 2>/dev/null; then
    nohup /system/bin/sh -c 'echo $$ > /data/local/tmp/reich-lmk-guard.pid; while true; do if pidof lmkd >/dev/null 2>&1; then setprop ctl.stop lmkd; fi; sleep 10; done' >/dev/null 2>&1 &
fi
