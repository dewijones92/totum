---
title: 📶 The Pi reads the Bluetooth signal far more often than it uses it
kind: todo
status: open
priority: low
area: performance
updated: 2026-12-25
---

# 📶 The Pi reads the Bluetooth signal far more often than it uses it

Found by reading the code on 25 December 2026 (a hunt for work done more often than needed). The rates come from the code; no
CPU, battery or disk use was measured.

`server/systemd/totum-bt-link.sh` starts about 12 small programs for each connected device every 15 s (`hcitool con`, then `rssi`,
`lq`, `tpl`, each with an `awk`, and `tr`, `date`, `mv`, `sleep`): about 2,900 an hour for one speaker, day and night. A deck
logs the reading once every 30 s, and only while that speaker plays.

**What to do.** Read every 30 s (`TOTUM_BT_LINK_EVERY`), which is safe: `LinkQuality.kt` calls a reading old only after 90 s. Better: read
only while something plays, which needs a sign from `totum serve` that the script can see.

**Why it waits.** The unit is installed by hand on the Pi, so a change here does not reach it. Do it with someone at the Pi.
