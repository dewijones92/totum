import subprocess, sys, glob, pathlib, xml.etree.ElementTree as ET
A = "app/src/main/java/com/dewijones92/totum/clock/"
L = "lib/clock/src/main/kotlin/com/dewijones92/totum/clock/"
U = "app/src/main/java/com/dewijones92/totum/ui/common/"
C = "core/playback/src/main/kotlin/com/dewijones92/totum/playback/"
M = "app/src/main/java/com/dewijones92/totum/"
P = M+"parts/"
D = "app/src/main/java/com/dewijones92/totum/doors/"
CUTS = {
 "app": [
  ("the padlock refuses", A+"ClockController.kt", "if (padlock.locked.value && !event.goesOnWhileLocked)", "if (padlock.locked.value && !event.goesOnWhileLocked && now.boot < 0)"),
  ("a refused sound is not sounding", A+"ClockController.kt", "if (!ports.sound()) soundingIds.value = emptySet()", "ports.sound()"),
  ("opening the padlock stops the sound", A+"ClockWiring.kt", 'if (!locked) quietAll("the padlock was opened")', ""),
  ("the loudness comes back", A+"LoweredPlayback.kt", "ours.close()", ""),
  ("a sound keeps to the fade", C+"PlayerLoudness.kt", "fade * LOWERED", "LOWERED"),
  ("lowered until the last sound is over", C+"PlayerLoudness.kt", "lowerings.remove(this)", "lowerings.isNotEmpty().also { lowerings.clear() }"),
  ("the locked clock shows the soonest", A+"BigOf.kt", "(soonest(now) ?: timers.lastOrNull())", "timers.lastOrNull()"),
  ("do not disturb is told", A+"EndSoundTrouble.kt", "inputs.filter == NotificationManager.INTERRUPTION_FILTER_NONE", "inputs.alarmVolume < 0"),
  ("a padlock is kept", U+"Padlock.kt", "        keep(locked)\n", ""),
 ],
 "lib": [
  ("elapsed time counts, not the wall", L+"Reading.kt", "if (sameBoot(mark)) elapsedMs - mark.elapsedMs else", "if (boot < 0) elapsedMs - mark.elapsedMs else"),
  ("something long past is silent", L+"TimerMachine.kt", "val sounds = lateMs <= SOUNDS_WITHIN_MS", "val sounds = lateMs >= 0"),
  ("the phone was off is told", L+"TimerMachine.kt", "!now.sameBoot(state.mark) && dueWallMs < now.bootWallMs", "dueWallMs < 0"),
  ("a minute more widens the disc", L+"TimerMachine.kt", "maxOf(timer.fullMs, left)", "timer.fullMs"),
  ("the screen stays on when locked", L+"BigViewRules.kt", '    locked -> ScreenAsk(true, "the padlock is on")\n', '    locked && settledForMs == 1L -> ScreenAsk(true, "the padlock is on")\n'),
  ("a sign comes once", L+"BigViewRules.kt", "at in nowMs until beforeMs", "at in nowMs..beforeMs"),
 ],
 "device": [
  ("the padlock stays to be seen at the end", A+"BigView.kt", "wayOutStays = timer?.ended == true", "wayOutStays = false"),
  ("no buttons while locked", A+"BigLayout.kt", "if (!scene.locked) BigControls(scene, clock, doors)", "BigControls(scene, clock, doors)"),
  ("a tap anywhere stops the sound", A+"BigView.kt", "if (scene.sounding.isEmpty() || scene.locked) return this", "if (scene.big.key.isNotEmpty()) return this"),
  ("dim is dim", A+"BigView.kt", "HoldBrightness(DIM_LEVEL.takeIf { choices.dim && end == null }", "HoldBrightness(DIM_LEVEL.takeIf { choices.dim && end != null }"),
  ("the end is heard", A+"TimerEndService.kt", 'voice.say(Utterance.Clip(R.raw.clock_time_is_up, "time is up"))', ""),
 ],
 "parts": [
  ("only our own icon locks", P+"PartDoors.kt", "lockAsItOpens && way == PartWay.OWN_ICON", "lockAsItOpens"),
  ("the icon's door is shut to others", "app/src/main/AndroidManifest.xml", '.parts.HomeIconActivity"\n            android:exported="false"', '.parts.HomeIconActivity"\n            android:exported="true"'),
  ("back leaves Totum", P+"PartRequests.kt", "if (part == null || activity == null || part != visiting) return false", "if (part == null || activity == null || part == visiting) return false"),
  ("one place for a part", M+"ui/library/LibraryParts.kt", "it.place == PartPlace.GRID && container.has(it)", "container.has(it)"),
  ("a paused timer is told", P+"PartNews.kt", "memory.timers.lastOrNull() ?: return null", "memory.timers.lastOrNull { it.running } ?: return null"),
  ("the report button is first", M+"ui/library/LibraryHub.kt", '            item(key = "report") { report() }\n            carryOnSection(carryOn)\n            item { GroupTiles(groups) }\n', '            carryOnSection(carryOn)\n            item { GroupTiles(groups) }\n            item(key = "report") { report() }\n'),
  ("no report button under the kid lock", M+"ui/library/ReportOnTop.kt", "if (!kidLocked) SendReportRow", "if (!kidLocked || kidLocked) SendReportRow"),
  ("back is ignored while locked", M+"ui/common/PadlockStage.kt", 'if (locked) {\n        BackHandler {', 'if (locked && tag.isEmpty()) {\n        BackHandler {'),
  ("the locked clock stays the big one", M+"clock/ClockActivity.kt", "if (clock.padlock.locked.value && !ended)", "if (clock.padlock.locked.value && !ended && asked != null)"),
  ("nothing below the report button moves", M+"ui/report/SendReportRow.kt", "vertical = 6.dp", "vertical = 16.dp"),
 ],
 "r3": [
  ("the Library closes Settings when Account is asked for", M+"ui/library/LibraryScreen.kt", "        inside.account = null\n", ""),
  ("Totum's page steps aside for a link", P+"PartDoors.kt", "if (open(activity, key, PartWay.LINK)) makeWay(activity, key)", "if (open(activity, key, PartWay.LINK) && key == null) makeWay(activity, key)"),
  ("the parts are asked again when karaoke changes", M+"ui/library/LibraryParts.kt", "remember(container, karaoke) {", "remember(container, karaoke.isOn || true) {"),
 ],
 "r1": [
  ("Ask takes away what would cover it", M+"ui/AppShell.kt", '        uncover("Ask asked for")\n        pages.clear()\n', ""),
  ("Account asked for closes Settings", M+"ui/account/AccountScreen.kt", "if (asked == LibraryPage.ACCOUNT) showSettings = false", "if (asked == LibraryPage.HOME) showSettings = false"),
  ("back closes Settings and shows Account", M+"ui/account/AccountScreen.kt", "BackHandler(enabled = showSettings)", "BackHandler(enabled = false)"),
  ("Totum's own icon is moving on", P+"PartRequests.kt", "intent.action != Intent.ACTION_MAIN ||", "intent.action != null ||"),
 ],
 "r9": [
  ("one place for a part, cards too", M+"ui/library/LibraryParts.kt", ".filter { it.place == PartPlace.GRID }", ""),
  ("an unknown part is told", P+"PartDoors.kt", "if (part == null) container.teller.failed(context.whyNot(answer), TAG) else go(context, part, way)", "if (part != null) go(context, part, way)"),
  ("the trip's page offers its icon", M+"ui/library/LibraryScreen.kt", "PartOnScreen(TotumPart.of(open))", "PartOnScreen(TotumPart.of(open).takeIf { it != TotumPart.TRIP })"),
 ],
 "doors": [
  ("steering waits for its switch", D+"DoorKeeper.kt", "Entrance.STEERING -> steering", "Entrance.STEERING -> steering || !steering"),
  ("the entrance is checked", D+"DoorKeeper.kt", "entrance?.substringAfterLast('.') != door.entrance.entry", "entrance == \"nowhere\""),
  ("the kid lock shuts all", D+"DoorKeeper.kt", "kidLocked -> TurnedAway.KID_LOCK", "kidLocked && nowMs() < 0 -> TurnedAway.KID_LOCK"),
  ("a length has a longest", D+"Knock.kt", "letter.number(AlarmClock.EXTRA_LENGTH)?.takeIf { it in TIMER_SECONDS }", "letter.number(AlarmClock.EXTRA_LENGTH)?.takeIf { it > 0 }"),
  ("a link starts nothing", D+"Knock.kt", "return Read.Understood(Knock.FillTimer(seconds * TimerLengths.SECOND_MS, name))", "return Read.Understood(Knock.StartTimer(seconds * TimerLengths.SECOND_MS, name, false))"),
  ("others hear only when switched on", D+"DoorSwitches.kt", "if (held.value.timerNews) ports.announce(news)", "ports.announce(news)"),
  ("a deleted timer ended early", A+"TimerNews.kt", "early = after.timer(it.id) == null", "early = false"),
  ("the clock's padlock refuses in words", D+"DoorActs.kt", "        if (container.clock.padlock.locked.value) return clockIsLocked()\n        val id", "        val id"),
  ("the steering entrance is shut at first", "app/src/main/AndroidManifest.xml", '            android:enabled="false"\n', ""),
  ("back is ignored while locked", M+"ui/common/PadlockStage.kt", 'if (locked) {\n        BackHandler {', 'if (locked && tag.isEmpty()) {\n        BackHandler {'),
  ("the locked clock stays the big one", M+"clock/ClockActivity.kt", "if (clock.padlock.locked.value && !ended)", "if (clock.padlock.locked.value && !ended && asked != null)"),
  ("nothing below the report button moves", M+"ui/report/SendReportRow.kt", "vertical = 6.dp", "vertical = 16.dp"),
  ("a refused call says why", M+"ui/settings/ForOtherAppsScreen.kt", "note.refusal?.let {", "note.refusal?.takeIf { note.answered }?.let {"),
  ("wrong knocks have a limit", D+"DoorKeeper.kt", "if (strays.size >= MOST_STRAYS)", "if (strays.size >= MOST_STRAYS && now < 0)"),
  ("what was renewed is remembered", M+"pins/HomeScreenShortcuts.kt", "Boolean = key in renewed", "Boolean = key in renewed && key.isEmpty()"),
  ("a locked clock is not quieted", D+"DoorActs.kt", "        if (container.clock.padlock.locked.value) return clockIsLocked()\n        val sounding", "        val sounding"),
  ("an old icon is moved", M+"pins/HomeScreenShortcuts.kt", ".setIntent(HomeIconActivity.intent(context, deepLink(key, locksOnOpen(old.intent.data))))", ".setIntent(old.intent.putExtra(\"key\", key))"),
  ("a timer says who asked", M+"clock/TimersPart.kt", "timer.askedBy?.let {", "timer.askedBy?.takeIf { it.isEmpty() }?.let {"),
  ("what was filled in waits", M+"clock/TimersPart.kt", "        name = it.name\n", ""),
  ("one place for a part, cards too", M+"ui/library/LibraryParts.kt", ".filter { it.place == PartPlace.GRID }", ""),
  ("an unknown part is told", P+"PartDoors.kt", "if (part == null) container.teller.failed(context.whyNot(answer), TAG) else go(context, part, way)", "if (part != null) go(context, part, way)"),
  ("only our icons start a pin", M+"MainActivity.kt", "PinIcons(container).refuseTheOpenDoor(this, key)", "PinIcons(container).play(this, com.dewijones92.totum.pins.PinIconTap(key, true)) {}"),
 ],
}
which = sys.argv[1]
if which in ("device", "parts", "r1", "r3", "r9", "doors"):
    for name, path, old, new in CUTS[which]:
        f = pathlib.Path(path); was = f.read_text()
        assert was.count(old) == 1, name
        f.write_text(was.replace(old, new)); print("cut:", name)
    sys.exit(0)
task = {"app": [":app:testDebugUnitTest", "--tests", "com.dewijones92.totum.clock.*", "--tests", "com.dewijones92.totum.ui.common.PadlockTest"], "lib": [":lib:clock:test"]}[which]
results = {"app": "app/build/test-results/testDebugUnitTest/*.xml", "lib": "lib/clock/build/test-results/test/*.xml"}[which]
unseen = 0
subprocess.run(["./gradlew", "--continue", "-q", *task], check=True)
print("with everything in place: green", flush=True)
only = sys.argv[2:]
for name, path, old, new in [c for c in CUTS[which] if not only or c[0] in only]:
    f = pathlib.Path(path); was = f.read_text()
    assert was.count(old) == 1, (name, was.count(old))
    f.write_text(was.replace(old, new))
    for x in glob.glob(results): pathlib.Path(x).unlink()
    r = subprocess.run(["./gradlew", "--continue", "-q", *task], capture_output=True, text=True)
    f.write_text(was)
    red = [f"{c.get('classname').split('.')[-1]}: {c.get('name')}" for x in glob.glob(results) for c in ET.parse(x).iter("testcase") if c.find("failure") is not None]
    ran = len(glob.glob(results))
    print(f"\nWITHOUT «{name}»: {'RED' if red else 'NOT SEEN' if ran else 'DID NOT COMPILE'}")
    for t in red: print("   ", t)
    if not red:
        unseen += 1; print("\n".join((r.stdout + r.stderr).splitlines()[:15]))
    sys.stdout.flush()
sys.exit(1 if unseen else 0)
