#!/system/bin/sh
# Remove the old lmkd persist overrides and reload lmkd without stopping it.
#
# History: scripts/lmk-tune.sh used to raise persist.lmk.*_min_adj to 1000,
# disable the Moto/minfree/heaviest strategies and trigger lmkd.reinit. Those
# overrides made lmkd kill foreground apps (including TOP and IME) in a chain
# under memory pressure, and killing a WebView renderer made Android SIGKILL
# the host app (fixed in the app via onRenderProcessGone recovery too).
# lmkd MUST keep running: stopping it breaks boot (ActivityManager waits on
# the lmkd socket). Stock Android/Motorola properties are safe defaults.
for key in critical_min_adj kswapd_min_adj direct_reclaim_min_adj \
           after_kill_min_adj medium_min_adj boost_min_adj freeze_min_adj \
           use_moto_strategy kill_heaviest_task kill_heaviest_ordered \
           use_minfree_levels debug; do
    resetprop -d "persist.lmk.$key" 2>/dev/null || true
done
resetprop -d persist.sys.lmk.reportkills 2>/dev/null || true
setprop lmkd.reinit 1 2>/dev/null || true
echo "lmkd persist overrides cleared; lmkd left running"
