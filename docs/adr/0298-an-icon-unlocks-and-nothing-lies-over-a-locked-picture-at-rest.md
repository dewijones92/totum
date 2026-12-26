---
title: An icon unlocks a locked screen, and at rest nothing lies over the picture
kind: adr
status: accepted
updated: 2026-12-26
---

# 298. An icon unlocks a locked screen, and at rest nothing lies over the picture

- Status: Accepted
- Date: 2026-12-26
- Amends: [ADR 251](0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md)
  (its points 5, 6 and 8: the corner that unlocks and the badge that stays) and
  [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the corner that leaves the kid lock when Android has not pinned the app); the same corner in the kids' games ([ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md))
- Source: Dewi, 26 Dec 2026: "the full screen lock. It's good, but … I don't want to press, like the top left of the screen where
  there's no icon to unlock it. I want icons, but … I want them to disappear if the screen's not being touched … I want to be able
  to press icons to lock and unlock." The details below are the coordinator's and Claude's, while Dewi is away.

## Context

Locking had a button. Unlocking was a 3-second hold on a corner of 72 dp with nothing drawn on it, and a badge at the top had to
say in words where that was. The badge stayed over the picture for as long as the lock was on. The kid lock had the same
unmarked corner, in a second copy of the code.

## Decision

1. **At rest nothing is drawn over a locked picture**, the badge included.
2. **A touch anywhere brings up an open padlock**, white on a dark round backing so that it reads over a white picture, with short
   words beside it. It sits where the padlock that locks sits, so both are done in one place. It stays while a finger is on the
   screen and fades 4 seconds after the last one lifts. For someone who asked Android for more time to act, it stays that long.
3. **It also shows as the lock lands**, and when a locked video opens: that is where the padlock was just tapped, and it is how a
   lock kept from before this change says how to get out.
4. **Unlocking is a 3-second hold on the icon.** A ring fills and the words count down. A tap or a shorter hold unlocks nothing and
   says to keep holding, because a child's stray tap must not unlock. Locking stays one tap.
5. **The touch that brings the icon up is never a hold on it**, however long it lasts and wherever it lands. The icon takes no
   touches until it is shown, and a finger that is already down stays with the sheet below. That is no hindrance to another finger:
   a child's hand may rest on the picture, even the hand whose 3-second hold locked it, while someone holds the icon.
6. **The unmarked corner is gone** from the player and from the kid lock over a video.
7. **In the kid lock the icon is there only while Android has not pinned the app.** Pinned, Android's own way out is the only one,
   as before, and an icon that does nothing would be a false promise. The kid-mode badge and the brightness slider come and go
   with the same touches, so they stay for 4 seconds instead of 3.
8. **With a screen reader** the icon is a button named "Unlock the screen", and its action needs no hold: a double tap there is a
   choice, not a stray touch. The locked picture has an action that brings the icon up.
9. **One shared piece**, `ui/common/UnlockPeek.kt`: `UnlockPeek` (what is shown, and until when), `LockedSheet` (takes every touch)
   and `UnlockIcon`. The hold is `holdToConfirm` over `HoldState`. The ring, the words and the count are now shared with the swipes
   switch (`ui/common/HoldRing.kt`, ADR 261).
10. **In the kids' corner it is the same icon, made quiet**, because a child plays there and touches all the time. It is small and
    pale with a dark edge, so that it reads on snow and on a night sky, and it does not move. It has no words until someone
    touches it: a tap says to keep holding for 4 seconds, a hold shows the ring and the count on the dark round. It stays for
    10 seconds after the last touch and fades slowly, so a grown-up who takes the phone back mostly finds it there. The touches
    go on to the game (`bringsUpTheWayOut` watches and takes nothing). It stands in the one place the games leave free: top left
    upright, under 🏠 sideways. Like the kid lock's, it is there only while Android has not pinned the app. This replaces the
    unmarked corner there too (ADR 285).

## Consequences

- Nobody can see at a glance that a screen is locked. The first touch says so. That is what was asked for, and it reverses point 6
  of ADR 251.
- A child who holds the icon for 3 seconds gets out. That was so for the corner too, but an icon invites more. The hold is what
  stands against it, and the kid lock with Android's pin is the stronger lock.
- With the animations off in Android the icon comes and goes at once, and the hold still takes 3 seconds.
- The hold on the picture that locks (ADR 251, point 2) is unchanged.
- Log lines, under `gesturelock` and `kidlock`: what brought the icon up, a hold let go early with its length, and what unlocked.
