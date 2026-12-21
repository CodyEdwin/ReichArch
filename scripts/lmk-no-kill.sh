#!/system/bin/sh
# Disable automatic app killing by Android lmkd on ReichArch devices.
# lmkd reads ro.lmk.* thresholds; KernelSU's resetprop updates them in place.
# 1001 is above the maximum oom_score_adj (1000), so lmkd selects no victim.
RP=/data/adb/ksu/bin/resetprop
[ -x "$RP" ] || RP=$(command -v resetprop 2>/dev/null || true)
for key in critical_min_adj kswapd_min_adj direct_reclaim_min_adj \
           after_kill_min_adj medium_min_adj boost_min_adj freeze_min_adj; do
    setprop persist.lmk.$key 1001
    [ -n "$RP" ] && "$RP" ro.lmk.$key 1001
done
for item in use_moto_strategy:false kill_heaviest_task:false \
            kill_heaviest_ordered:false use_minfree_levels:false; do
    key=${item%%:*}
    val=${item##*:}
    setprop persist.lmk.$key "$val"
    [ -n "$RP" ] && "$RP" ro.lmk.$key "$val"
done
# Reinit reloads some values; restarting lmkd guarantees all ro.lmk.* values
# take effect even if init cached them at early boot.
setprop lmkd.reinit 1
setprop ctl.restart lmkd
