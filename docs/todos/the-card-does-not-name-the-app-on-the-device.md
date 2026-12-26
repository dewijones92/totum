---
title: The card does not name the app that answers on the device, or its version
kind: todo
status: open 2026-12-26
priority: low
updated: 2026-12-26
---

# The card does not name the app that answers on the device, or its version

The card "What is happening" ([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)) names the device and its
model. A TV can have several apps that take what is cast (CastBay, Kodi, the TV's own), and they do not play the same things. So
which one answered, in which version, would help whoever reads the card or a report.

Nobody asks for it yet, so the card does not mention it. The first draft had empty fields for it, and they were taken out.

Cure: each way of sending says what it knows when it connects. DLNA has `modelName`, `modelNumber` and the `SERVER` header of the
description, Kodi answers `Application.GetProperties` (name, version), Chromecast has the name of the running app in its status, AirPlay
has `srcvers`. Then `Receiver` gets one field for it, `SendingRecorder.receiver` fills it, and the card and the log line name it. Test: the
CastBay job in CI has a real receiver of each kind.
