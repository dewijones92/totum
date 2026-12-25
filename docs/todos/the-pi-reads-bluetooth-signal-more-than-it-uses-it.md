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

**What to do**, with someone at the Pi and with Dewi's yes, because the unit is installed by hand and a merge changes nothing there:

1. In the repository, change the default in `server/systemd/totum-bt-link.sh` from 15 to 30 seconds
   (`every=${TOTUM_BT_LINK_EVERY:-30}`), change "every 15 s" in [`server/README.md`](../../server/README.md), run
   `python3 server/systemd/totum_bt_link_test.py` in CI, and merge.
2. On the Pi, look first: `systemctl cat totum-bt-link.service` (is `ExecStart` still the script in the checkout, and is
   `TOTUM_BT_LINK_EVERY` set anywhere?) and `journalctl -u totum-bt-link -n 5 --no-pager` (it says "every 15s").
3. Bring the Pi's checkout to the merged `main` and check that the script there says 30.
4. `sudo systemctl restart totum-bt-link.service`.
5. Check: the journal now says "every 30s", and with a speaker connected the `at=` number in
   `/var/lib/totum-fetch/home/.totum/bt-link/` goes up by about 30 each time.
6. Play something on that speaker for two minutes: the deck's log lines still carry `rssi` and `lq`, none marked old.

30 seconds is safe: `LinkQuality.kt` calls a reading old only after 90 s. To go back, set the number to 15 and restart the unit.

**Later, and worth more:** read only while something plays. That needs a sign from `totum serve` that the script can see, for example a
file it touches while a speaker plays.
