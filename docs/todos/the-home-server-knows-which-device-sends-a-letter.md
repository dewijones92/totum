---
title: The home server knows which device sends a letter
kind: todo
status: open
area: home-server
priority: low
updated: 2026-12-29
---

# The home server knows which device sends a letter

When a phone controls a device ([ADR 344](../adr/0344-a-phone-controls-a-device-of-the-family.md)), the home server believes the id that stands in
each letter. So a signed-in device can say that it is another one. It cannot read an order or make one, because orders are sealed. It can
take the other's place, and so block an order or hold it back for up to half a minute.

**What is there already:** the sign-in service answers nginx with the id of the sign-in (`X-Totum-Device`, `server/totum-auth/server.py`). The
lines that make nginx hand it on, and overwrite what a caller sends, are in [ADR 341](../adr/0341-my-devices-who-is-signed-in-and-a-way-to-end-it.md).

**To do:**

1. nginx hands the id on to `totum-fetch`. This is a change on the Pi, so Dewi says yes first.
2. `FamilyRoutes` compares it with the `from` or `me` of each letter, and refuses one that belongs to another sign-in. The apps and the letters
   stay as they are.
3. Letters that come as `legacy`, from a server that still accepts the old shared token, are refused.

**To decide then:** the id in a letter is the app's own and stays the same after a new sign-in, while the id of a sign-in changes. So the server
has to learn which belong together, also after a restart, and a device that signs in again must get its place back. `/devices/tell` brings both
ids already, but the app's own one is only said there, not proven.

**Tests owed:** a letter in another device's name is refused through the real token check; the same device is let in after a new sign-in and
after a restart; the shared token is refused.
