#!/system/bin/sh
# Safely raise Android lmkd's victim thresholds on ReichArch without stopping
# lmkd. lmkd MUST keep running: stopping it breaks boot (ActivityManager waits
# on the lmkd socket) and causes swap thrash/lag under memory pressure.
# Persist-only properties are read by lmkd on every boot; no boot hooks needed.
for key in critical_min_adj kswapd_min_adj direct_reclaim_min_adj \
           after_kill_min_adj medium_min_adj boost_min_adj freeze_min_adj; do
    setprop persist.lmk.$key 1000
done
for item in use_moto_strategy:false kill_heaviest_task:false \
            kill_heaviest_ordered:false use_minfree_levels:false; do
    key=${item%%:*}
    val=${item##*:}
    setprop persist.lmk.$key "$val"
done
setprop lmkd.reinit 1
