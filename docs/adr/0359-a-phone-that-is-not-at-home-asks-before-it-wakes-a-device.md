---
title: A phone that is not at home asks before it wakes a device, and a wake can be taken back
kind: adr
status: accepted
updated: 2026-12-30
---

# 359. A phone that is not at home asks before it wakes a device, and a wake can be taken back

- Status: Accepted (Dewi's wish of 30 Dec 2026; how it is done is Claude's choice). Not seen on a real TV.
- Date: 2026-12-30
- Changes: [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md) in one point: picking a sleeping device wakes it at once only from home.
- Builds on: [ADR 177](0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md), which says how a device comes on and goes off.

## Context

A slip of the finger in the list of devices can switch on a TV that nobody is looking at. Seconds later another device is chosen
again, and the TV still comes on. After that nothing offered to switch it off: the button stood only beside the *chosen* device, and
only while that was not known to be asleep.

"At home", as [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md) has it, means that the home server answered over
Wi-Fi. That is true in a café too. Whether the phone is *in the house* is a different question, and Totum already asks it before it
lends a TV a file: does the server answer at its address inside the house?

Switching off had a weakness of its own. The Pi gives a webOS TV 5 s to connect, most questions get their answer in that time and
some do not. A question about the power may be lost, because the next one comes soon. A switch off was lost for good.

## Decision

### One gate for everything that wakes

Every start goes to the Pi through `TargetsRepository.queue` or `control`, and both ask `WakeGate` first when the device sleeps and
what is sent would bring it on. What brings a device on is one rule for the phone and the Pi (`needsTheDeviceOn` in `:core:data`), so
a new kind of start cannot be forgotten on one side.

| Where the phone is | What happens |
|---|---|
| Surely at home | It wakes at once, as before |
| Surely not at home, or it cannot tell | "😴 *TV* is asleep. Wake it up?" with 💡 Wake it, 📋 Only open its queue, Cancel. When something would play, it says what |
| Not at home, kid lock on | Nobody is asked and nothing wakes. A line says so |
| Not at home, no page of the app in front (lock screen, headset) | Nothing wakes. A line says so |

**Asked:** picking a device in any list; Play on…, Send to…, and the way out offered with a refused item; showing a photo on it; Play, Next,
Previous and a tap on an item of its queue; adding or playing next where nothing is loaded, because that starts too; shuffle and play; 💡 Wake on its page; the
lock screen's buttons.

**Not asked:** the treat button and everything else a grown-up set up to happen by itself (`setUpBefore`); a sleep timer; pausing,
stopping, seeking, the volume, and changes to a queue that start nothing. None of the last group wakes anything.

- A stick can be on while its TV sleeps. The Pi then says which TV a start would wake (`alsoWakes`), and the question names that TV.
  While the Pi holds its link to the stick, the next item opens no new one and wakes nothing, so nothing is asked.
- One yes counts for a minute and for that device, so "Play on…" asks once. A switch off ends it.
- "Only open its queue" sends nothing to the Pi and makes that device the one in view. Reading the devices never wakes one.
- A file of this phone that no device can fetch from where the phone is, is refused before anything is asked.
- Cancel after a pick goes back to the device chosen before.
- What is declined does not start on the phone instead. Nobody asked for sound here.
- When the last look at the devices is older than 10 s, they are read again before anything starts.
- Finding out where the phone is takes up to 0.7 s. The queue opens at once and the question comes when it is known.
- A new question takes the place of an open one, and the old one then wakes nothing. A question left alone goes away after 5 minutes.

### A way back

A row above the picker on every tab says "💡 *TV* is awake" with 🔌 Switch it off again and ✅ Leave it on. It stays for 10 minutes, or until
something plays there or the device sleeps. It is put down as the wake goes out, and taken away again when the home server refuses that.

- **It shows also when another device is chosen by then**, and also when the person went back while the TV was still coming on. Then it says
  "⏰ *TV* is waking up", and a tap is taken at once: the Pi waits until the TV can be told, at most 20 s, and switches it off. A switch off that
  arrives while the Pi waits for the device to come on ends that wait.
- What it was coming on for is called off with it, and does not play on the phone instead.
- Cancel on "waking up" in the progress strip does the same, if this phone sent the wake.
- After a wake from away with nothing playing 10 minutes later, one silent notification says "💡 *TV* is still on", with the same button.
  That look is made too when something played there and stopped, or did not start. The notification goes once it is not true any more.
- A tap on that button counts for 5 minutes. A phone with no network that finds one later asks again, and so nothing goes off long after
  the tap. When something plays there by then, it stays on and the notification says so. When the home server does not say how the
  device is, nothing is switched off either: the notification says why and keeps its button.
- Totum never switches a device off by itself because of this.

### Switch off is where the devices are

Each device that can be switched off and is not known to be asleep has "🔌 Switch off *TV*" in every list of devices, whichever one is
chosen. From a list it asks first when something plays there, and names it: somebody may be watching.
A TV and the sticks on it are one screen: the Pi says whose screen a stick is on (`shownOn`), and what plays on one of them is asked about
when another is switched off, also from its own page.

### Switching off for certain, or saying that it is not certain

- For a switch off the Pi waits 10 s for the connection instead of 5, and tries once more when the first try failed within 15 s.
  A look at the power keeps its 5 s.
- When that does not work, a stick shown on that TV is put to sleep, which tells the TV over HDMI-CEC to go to standby. The way through
  the stick was there for waking already. A sleeping stick is not woken for it: that would wake the TV.
- `turnOff` is never sent twice without a look in between, because a second one may switch an LG on.
- There are three answers and not two: off, not switched off (with the reason), and "⚠️ asked to switch off, but it does not say whether
  it is off". Unless it was off for certain the Pi looks again, so a power that was read before the wake is not taken for the answer.
- A TV that webOS says is neither active nor off, such as one with its screen saver, does not count as off.
- The reason says how far the connection came, such as "its certificate came and nothing after it".

## What follows from it

- An older Pi knows no `alsoWakes` and no `shownOn`. Until the Pi is updated, a stick that wakes its TV is not asked about, and neither is
  switching off a TV on which a stick plays.
- A phone that has never learned the address inside the house cannot tell where it is, and asks. It learns it with the first answer of
  the Pi.
- Times are counted with the clock that goes on while the phone sleeps, or an old look at the devices would pass for a fresh one.
- With no clear answer from the home server the way back stays, because the wake may have arrived.
- The log has a line for each question with its inputs and answer, for each wake this phone sent, and for why a way back ended.

## Not seen yet

A real TV being switched off through its stick, and the notification after a real ten minutes. The tests use stand-ins: a TV that
finishes TLS and then says nothing, a fake adb and a fake webOS TV.

## Alternatives not taken

- **"At home" as ADR 169 has it.** True on any Wi-Fi, so it would not have asked where asking matters.
- **Asking at home too.** Somebody on the sofa sees what comes on.
- **Switching off by itself when nothing was started.** Somebody at home may have begun to use the TV.
- **Undo only, and no question.** The TV is on by then.
