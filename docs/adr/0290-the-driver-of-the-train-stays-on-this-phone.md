---
title: The driver of the kids' train has a name and a face, and they stay on this phone
kind: adr
status: accepted
updated: 2026-12-26
---

# 290. The driver of the kids' train has a name and a face, and they stay on this phone

- Status: Accepted (Dewi, 26 Dec 2026, asked for a name and a profile picture in the kids' corner; the shape is the coordinating agent's and Claude's)
- Date: 2026-12-26
- Extends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md),
  [ADR 288](0288-a-grown-up-says-a-word-and-the-recording-stays-on-this-phone.md)

## Context

A name and a face make the games a child's own. They are also the most personal things that Totum could hold.

## Decision

**The child drives the train.** A grown-up sets a name (16 letters at most) and a face on the grown-up's page: a photo, or one of eleven of the app's animals. The face
looks out of the engine's window, the name is on its side, and both are at the top of the first screen. Both are optional. Without them everything looks as before.

- **The photo comes from Android's photo picker**, so Totum needs no permission and sees only the photo that was picked. The grown-up moves it into a circle.
- **What is kept is a new picture**, 320 by 320, made from the pixels alone. The place, the time and the camera written in the photo are not in it.
- **The hello is a grown-up's own voice.** "Hello, …" is recorded like any word of ADR 288, with the same rules (4 seconds, an alarm or a call ends it, nothing under
  the lock), and is said when the games open. No made voice says a name: it would say many of them wrongly.
- **One tap deletes** the name, the face and the hello.

**It stays on this phone.** The files are in Android's folder that is in no backup (`noBackupFilesDir/kids-driver`; the hello is beside the other recordings). They are not in Totum's
own backup, a report, a state dump, a log, on the home server or on a speaker or TV. A report says only `kidsCorner.driver`: nobody, animal or photo, or that it is not read yet.

**It is read when the corner or its page opens, and written off the main thread, one write after the other.** Totum makes the kids' corner while it starts, because the backups
ask for its settings, so reading a photo there would hold up the start. Each write keeps what is seen at that moment, so the last letter typed wins and nothing written
late brings a deleted name or face back. When the phone cannot save it, the page says so.

**A report takes no picture while a name or face is on the screen** (`NotInReports`). A report can carry a copy of the window, made by holding the top right corner. In the
games that gesture is off, but on the grown-up's page it works, so the copy is not made there once a driver is set. The report itself still goes, and says that it has no
picture. A person can still add a screenshot by hand.

## Alternatives not taken

- **Painting over the face in the copy**: one new place that shows the face and is forgotten would be enough to send it.
- **A name spoken by the app's voice**: see above.
- **More than one driver**: nobody asked for it, and choosing between them would be one more screen before the games.
- **The name in a backup**: a backup can go to a home server or into a cloud folder.
