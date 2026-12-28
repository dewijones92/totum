---
title: Totum TV plays what other apps send over DLNA, once somebody at the TV allowed it
kind: adr
status: accepted
updated: 2026-12-28
---

# 315. Totum TV plays what other apps send over DLNA, once somebody at the TV allowed it

- Status: Accepted. Nothing here has been tried on a real TV or with an app from somebody else.
- Date: 2026-12-28
- Extends: [ADR 297](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) (Totum TV follows the phone's own link)
- Builds on: [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (one Kotlin DLNA stack, so far only for sending)
- Source: Dewi, 28 Dec 2026: "Maybe make this TV app receive any format? E.g. Chromecast, Apple TV, etc, any we have in our repo. Boot on
  startup? Broadcasting its presence on the network?" How it is done is Claude's choice, while Dewi is away.

## Context

Totum TV plays only what a paired Totum phone sends. Other apps, and Windows, cannot find it. This repo already speaks three foreign
protocols from the sending side: DLNA, AirPlay and Google Cast. The question is which of them a TV app of ours can honestly answer.

| Protocol | Can Totum TV receive it? | Why |
|---|---|---|
| **DLNA** (UPnP MediaRenderer) | Yes, all of it | An open standard. Nobody has to sign anything. Many Android apps, some iPhone apps and Windows' "Cast to device" can send to it. |
| **AirPlay** | No, and it is not announced | See below. |
| **Google Cast** | No, and it never can be | See below. |

### Google Cast

A Cast sender asks the receiver to sign a random number with a certificate, and checks that the certificate leads to one of Google's own
roots. Only makers who have a contract with Google get such a certificate. The check is in the open source of Chrome's Cast library
(`cast/sender/channel/cast_auth_util.cc` in [openscreen](https://chromium.googlesource.com/openscreen/): "chains to a trusted Cast root").
The ways around it use keys that leaked from real devices. We do not use those. Google's "Cast Connect" lets a TV app answer only its own
phone app, so it does not help other apps either. A TV with Google Cast built in goes on receiving it by itself, beside Totum TV.

### AirPlay

Playing a video by its address is a simple, open part of AirPlay, and our own sender speaks it. The trouble is who would use it.

- An iPhone shows every receiver that announces itself, and then wants FairPlay, Apple's secret handshake. Kodi has the open part and no
  FairPlay: [its wiki](https://kodi.wiki/view/AirPlay) says that from iOS 9 on only sound works.
- [UxPlay](https://github.com/FDH2/UxPlay), which does work with today's iPhones, carries PlayFair, a reverse-engineered copy of FairPlay. Its
  own README says that "the legal status of that library is unclear", and that video by address works from one app only.
- Screen mirroring needs the same handshake. Protected video (rented films, most subscriptions) cannot be shown by any of them.
- There is no way to announce a receiver only to the apps that would succeed.

So announcing AirPlay would put this TV in the list of every iPhone and Mac in the house, where it then fails. Without announcing, no app finds
it. The Android apps that speak the open part speak DLNA as well. **It is not built.** An iPhone can send with an app that speaks DLNA.

### Kodi's own remote control

The Pi speaks it too, but only as a sender to Kodi. A TV that answered it would have to pretend to be Kodi. Not built.

## Decision

**Totum TV is a DLNA MediaRenderer beside its own link.** The code is in `:core:cast`, package `…cast.tv.dlna`, without Android, and reuses
the sender's own types (`UpnpSoap`, `UpnpXml`, `UpnpTime`, `SinkList`, `SsdpDiscovery`, `CastHttpServer`, `TvDoor`). `:tv` adds the screens, the
memory and what its decoders can do.

- **Finding.** It says that it is here on the multicast address of SSDP: at the start, every five minutes, and when the network comes back. It
  answers a search, and says goodbye when it stops. The name is the one its own link announces.
- **Ready without being open.** The service of ADR 297 now also runs when no phone is paired, as long as other apps may send. It starts with
  the TV and after an update. Totum TV has to be opened once after it was installed: Android starts nothing before that.
- **Three services**, version 1, with every action the standard requires: AVTransport, RenderingControl, ConnectionManager. Each tells changes
  as events. One item at a time: "next" is a new item from the sender.
- **An honest list.** What it says it plays is what Media3 can unpack **and** this TV has a decoder for, asked of Android. HLS and DASH are on
  it. Photos are not (yet), nor raw sound without a header.
- **What does not play says why**, on the TV, in the words of ADR 297, and the sender hears an error. Two reasons are new: protected, and "not a
  film or sound at a web address".

### Who may play here

DLNA has no password and names nobody. So:

- **The TV asks once for each new device**: "… wants to play on this TV", with its address. Allow is remembered. "Not now", Back or two minutes
  without an answer refuse, and after that the same device is not asked about again for two minutes. A device that stops and sends again
  gets the rest of its two minutes, not new ones. Until the answer nothing is fetched. The
  sender sees "loading" meanwhile, because most apps give up on a call after a few seconds.
- **The question opens with "Not now" chosen**, and Allow is one press down. It can appear at any moment, so OK alone never lets a stranger in.
- **A stranger never puts anything over another app.** The question waits until Totum TV is opened, for those two minutes. While something plays or a
  PIN is shown, a stranger is refused at once.
- **A device is known by its address on the network.** DLNA offers nothing better. A device that gets another address is asked about again,
  and one that takes over an allowed address is let in.
- **The settings page on the TV** has the switch for all of it, and forgets each allowed device by itself. Forgetting one stops what it plays.
- **Volume 0 is silent, whatever the TV says to it.** On some TVs, Android TV 8.1 among them, all sounds share one volume, and Android lets no
  ordinary app set that to 0 ("Not allowed to change Do Not Disturb state"). Then the player itself is silent, and so is the next one, until
  somebody sets a volume or turns the TV up or down. A TV at its loudest is turned down by one step then, so that
  "up" still does something. This is for a Totum phone as well. Totum TV asks for no permission for it. Sound that is passed on undecoded to a
  soundbar may not follow the player's own volume.
- **A Totum phone comes first.** While one has the TV, everybody else gets "the transport is locked". When one comes, what another app plays
  ends. The link, the pairing and the port of ADR 297 are not touched: the new door has its own port (8767) and its own limits, so that nobody can
  crowd out the phone there.
- **Only http and https**, for sound and pictures, redirects included. The player that plays a phone's stream still refuses every other address.
- **Bounds:** 64 KB for a request, eight callers at a time, sixteen listeners for events and four for each address, only from the local
  network. Events go only to the address that asked for them, so the TV cannot be made to call anybody else (the "CallStranger" fault). A call
  must name the TV by number and carry the header a web page cannot send without asking, so a web page in a browser cannot steer it.
- What is played, its address and its title are told only to the device that sent it.

### On a Totum phone

Such a TV is found twice, by its own link and by DLNA. The DLNA identity is made from the TV's own (`rendererIdOf`), so the phone knows that both
are one, whatever the network cards or the names. It shows it once, by its own link. That also holds for a paired TV that is only remembered.

## What somebody on the same Wi-Fi could still do

- See that a TV called Totum is here, what it can play, and whether it plays something.
- Put the question on the screen while Totum TV is open and nothing plays, each device once in two minutes.
- Take the address of an allowed device, and play here. Turn the switch off if that matters.
- An allowed device can make the TV fetch any web address, as in any media player. It gets nothing of the answer back.

## Consequences

- The service that keeps the TV ready runs from the first time Totum TV is opened, not only from the first pairing. Whoever wants
  neither turns "Always ready" off.
- The waiting screen has one button, Settings. "Always ready" and forgetting phones moved there, beside the new switch.
- Tests: the repo's own `DlnaControl` and `SsdpDiscovery` are the clients, over real sockets, and `CastControlContract` runs against the real
  renderer. On the TV emulators a film sent over DLNA is asked about, allowed, played, paused and moved on; on Android 16 an allowed app
  also opens Totum TV by itself.
- **Not proven:** other people's apps and Windows against it, a real TV, and a network whose router does not pass multicast on.
- Later: photos, a list of items that follow each other without a gap, and a row for Totum TV in the receiver matrix
  ([todo](../todos/totum-tv-receives-more-from-other-apps.md)).
