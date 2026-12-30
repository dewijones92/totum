---
title: Kodi for Android loses the picture after a jump now and then
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-30
---

# Kodi for Android loses the picture after a jump now and then

Seen once in the receiver matrix, on the emulator, with a film in pieces: run
[52687700678](https://github.com/dewijones92/totum/actions/runs/52687700678), first attempt. After the jump to 65 s Kodi stood still. The step after it, the
pause, was red only because of that. The next film played.

**What happened there, from the logs of that run:**

- Totum sent one command, the jump. Kodi took it ("demuxer seek to: 65000, success") and needed no new bytes. It is the same in green runs.
- Kodi starts its sound and its picture again after a jump and waits for both. The sound came after 0.3 s. The picture never came, and after 5 s Kodi
  stopped waiting, with its clock standing.
- The decoder of the emulator said "non-existing PPS 0 referenced" 15 times in the 0.2 s after the jump. So it had lost the setup data (SPS and PPS) that Kodi
  gives it once after each reset. A green run that was compared has no such line.
- In seven runs, 34 other jumps to 65 s got their picture, 7 of them after Kodi had opened the film twice, as it had here.

**Not proven:** how the data was lost. Kodi sent it 2 ms after it reset the decoder, and the decoder threw away old frames 13 ms after that, so a race is
likely. But that order was there in a green run too. Not known: whether a real Android TV does this. Kodi's list of issues was not searched.

**To do:** nothing while it stays this rare, and the test is not made wider for it. If it comes back, count it here with its run. If it is seen on a real
device: jump once more to the same place when a device stands still after a jump.
