import glob, shutil, subprocess, sys, xml.etree.ElementTree as E
K='core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/tv/'; C='cli/src/main/kotlin/com/dewijones92/totum/cli/serve/cast/'
S=K+'TvSeal.kt'; Y=K+'TvKeys.kt'; O=K+'TvPort.kt'; A=K+'TvCalls.kt'; Q=K+'HomeKey.kt'; N=K+'TvNotes.kt'; W=K+'TvWay.kt'; R=K+'TvReceiver.kt'; L=K+'TvHomeLine.kt'
F='app/src/main/java/com/dewijones92/totum/cast/TvFromHome.kt'
SETS={'seal':(':core:cast:test','core/cast',['*TvSealTest','*TvPortTest','*HomeKeyTest','*ATvPlaysFromHomeTest','*TvPairingTest','*TotumTvControlTest'],[
   ('nothing planted',S,'',''),
   ('a sealed key counts twice',S,'if (numbers.use(once)) Unsealed.Yes(text)','if (numbers.use(once) || once.isNotEmpty()) Unsealed.Yes(text)'),
   ('the seal is not tied to its number',Y,'for:${purpose.word}:once:$once','for:${purpose.word}'),
   ('the seal is not tied to its direction',Y,'to:${to.word}:for:','for:'),
   ('the pairing is not tied to the id of the TV',Y,'"${phoneId.length}:$phoneId$tvId"','"${phoneId.length}:$phoneId"'),
   ('another TV at the address is taken for this one',A,'if (tvId == null || tv.id == tvId)','if (tvId == null || tv.id.isNotEmpty())'),
   ('the TV need not prove who it is',A,'if (TvKeys.proven(secret, given, dare))','if (given.proof.isNotEmpty())'),
   ('a sealed key of anybody is opened',O,'opened == Unsealed.No.NOT_FROM_THE_PAIRED_ONE -> TvRefusal.NOT_PAIRED','opened == Unsealed.No.NOT_FROM_THE_PAIRED_ONE -> TvRefusal.NOT_UNDERSTOOD'),
   ('an address without https is called',Q,'uri.scheme == "https" || uri.scheme == "http" && host in THIS_DEVICE','uri.scheme == "https" || uri.scheme == "http"')]),
 'line':(':core:cast:test','core/cast',['*AVisitedTvForgetsTest','*ATvPlaysFromHomeTest','*TotumTvControlTest','*ATvThatIsOutOfReachTest'],[
   ('nothing planted',L,'',''),
   ('the address is in the log of a failure',W,'throw IOException(e.javaClass.simpleName).apply { stackTrace = e.stackTrace }','throw IOException("$base ${e.message}", e)'),
   ('a refused token is kept and tried on',W,'answer.status == Http.UNAUTHORIZED','answer.status == Http.CONFLICT'),
   ('forgetting the phone leaves the key',R,'        memory.forget(phoneId)\n        home.settle()\n','        memory.forget(phoneId)\n'),
   ('playing from home is no use of a visit',R,'        home.tellsUse(visits::sees)\n',''),
   ('what a phone sends does not make home rest',K+'TvFloor.kt','holder?.takeIf { it !== this }?.rest()','holder?.takeIf { it === null }?.rest()')]),
 'phone':(':app:testDebugUnitTest','app',['*TvFromHomeTest','*NearbyRowTest','*TargetsRepositoryTest','*AnItemForASlowTvTest'],[
   ('nothing planted',F,'',''),
   ('only the item is sent, without its play handle','app/src/main/java/com/dewijones92/totum/cast/NearbyDeviceController.kt','selectOrConnect(device, pendingItem = item)','selectOrConnect(device, pendingItem = item?.item?.toPlayableOrNull())'),
   ('a token that was not handed over lives on',F,'if (mayBeIn) isToldLater','if (mayBeIn && !mayBeIn) isToldLater'),
   ('an owed sign-out is forgotten',N,'        note(TvNote.OWED, tvId, SAID)\n',''),
   ('forgetting a TV leaves it let in at home',N,'if (tvId in noted(TvNote.LET_IN)) owe(tvId)','if (tvId.isEmpty()) owe(tvId)'),
   ('what was owed ends the new token',N,'        note(TvNote.OWED, tvId, null)\n        note(TvNote.LET_IN, tvId, SAID)','        note(TvNote.LET_IN, tvId, SAID)'),
   ('a TV that has not heard whose it is is let in',F,'stayOf(device) != null &&','tvs.secretFor(device.deviceId.orEmpty()) != null &&'),
   ('a visited TV is let in as my own',F,'visit = stayOf(device) != TvStay.Mine','visit = false'),
   ('a film goes to a sound-only TV without a word','app/src/main/java/com/dewijones92/totum/targets/SoundOnlyQuestion.kt','state?.leavesOutThePictureOf(item) != true','state?.leavesOutThePictureOf(item) != null')])}
SETS['home']=(':cli:test','cli',['*ATvPlaysOnWithItsPhoneGoneTest','*FarTvControlTest'],[
   ('nothing planted',L,'',''),
   ('home does not hear the goodbye at once','cli/src/main/kotlin/com/dewijones92/totum/cli/serve/tv/FarTvs.kt','link.onBye = { id, _ -> listeners.closed(id) }','link.onBye = { _, _ -> }'),
   ('a goodbye is told again and again','core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/ScreenListeners.kt','        listener.lostTold = true\n',''),
   ('the token goes in no header',W,'HomeServerAuth.HEADER to homeKey.token, ',''),
   ('a refused token is kept and tried on',W,'answer.status == Http.UNAUTHORIZED','answer.status == Http.CONFLICT')])
P='core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/CastHttpServer.kt'
SETS['debt']=(':app:testDebugUnitTest','app',['*TvFromHomeTest'],[
   ('nothing planted',F,'',''),
   ('a new debt waits for the next outage',F,'tvs.notes.onOwed = { debts.update { it + 1 } }','tvs.notes.onOwed = { }'),
   ('a refused sign-out is not tried again',F,'while (isAnswering && !isAllTold()) {','if (isAnswering && !isAllTold()) {'),
   ('the pauses do not grow',F,'pauseMs = (pauseMs * 2)','pauseMs = (pauseMs * 1)'),
   ('it is told while home is silent',F,'while (isAnswering && !isAllTold()) {','while (!isAllTold()) {'),
   ('every failure counts as a new debt',N,'        if (!isNew) return\n','')])
SETS['cast']=(':core:cast:test','core/cast',['*CastHttpServerTest','*TvPortTest','*AVisitedTvForgetsTest'],[
   ('nothing planted',P,'',''),
   ('who calls as it stops is answered',P,'if (s.isClosed) {','if (s.isClosed && port > 0) {'),
   ('a TV with an old date says that it took too long',O,'            phone.isTooEarly -> TvRefusal.CLOCK_BEHIND\n            port == null','            phone.isTooEarly -> TvRefusal.TOO_LATE\n            port == null'),
   ('a TV with an old date asks for the PIN again',O,'TvRefusal.NOT_PAIRED else TvRefusal.CLOCK_BEHIND','TvRefusal.NOT_PAIRED else TvRefusal.NOT_PAIRED')])
M='core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/tv/'
AP='app/src/main/java/com/dewijones92/totum/'
SETS['r1cast']=(':core:cast:test','core/cast',['*ATvPlaysFromHomeTest','*OtherAppsPlayHereTest'],[
   ('nothing planted',R,'',''),
   ('the remote asks home for a pause',M+'TvRemote.kt','if (homeKey == null) return ask("playpause") { player.pause() }','if (homeKey != null) return ask("playpause") { player.pause() }'),
   ('what was paused here is asked for at home',M+'TvRemote.kt','inTouch && !isPausedHere','inTouch'),
   ('a silent home is asked and waited for',M+'TvRemote.kt','inTouch && !isPausedHere','!isPausedHere'),
   ('the place stands still while home is silent',R,'if (home.isPlaying || session','if (session'),
   ('the next song from home sends the phone away',R,'if (isTaken) session?.leave()','session?.leave()'),
   ('a paused song hides the question',R,'if (isAsked) null else session','session')])
SETS['r1home']=(':cli:test','cli',['*FarTvControlTest','*AFarTvPlaysThroughTheRealGateTest'],[
   ('nothing planted',R,'',''),
   ('nobody notices that a TV starts anew','cli/src/main/kotlin/com/dewijones92/totum/cli/serve/tv/FarTvs.kt','        link.onNewTab = listeners::closed\n',''),
   ('a line that drops counts as a new start','core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/ScreenLink.kt','        when {\n            before == null -> Diag','        if (before != null && before.byeAtMs == 0L) onNewTab(now.id)\n        when {\n            before == null -> Diag')])
Z=AP+'targets/SoundOnlyQuestion.kt'
SETS['r1phone']=(':app:testDebugUnitTest','app',['*TvFromHomeTest','*TargetsRepositoryTest','*SendToTargetTest','*AnItemForASlowTvTest','*DeviceMarksRecomputeTest'],[
   ('nothing planted',Z,'',''),
   ('only the first item is looked at',Z,'items.firstOrNull {','items.take(1).firstOrNull {'),
   ('it asks where nobody sees it',Z,'!isSeen -> sendAndTell','film.item.title.isEmpty() -> sendAndTell'),
   ('an old question is still there after a newer play',Z,'        drop("something newer is to play")\n',''),
   ('it sends and says nothing',Z,'        tell(state.target)\n',''),
   ('the phone plays one item of all that was chosen',AP+'cast/NearbyDeviceController.kt','        run?.let { runOnItsWay = it }\n',''),
   ('the place is from before the question',AP+'targets/SendToTarget.kt','{ sendWhatPlaysNow(targetId, label) }','{ sendTo(targetId, label, plan, snapshot) }'),
   ('nothing is owed before the token is there',F,'        tvs.notes.owe(id)\n        var mayBeIn','        var mayBeIn'),
   ('an unclear answer counts as a no',F,'mayBeIn = !made.isARefusal','mayBeIn = made.unreachable'),
   ('a clear no wipes what was noted',F,'tvs.notes.stands(id, before)','tvs.notes.stands(id, null)'),
   ('no marks away from home',AP+'targets/DeviceMarks.kt','PlayOn.reachable(listed, home, answers)','PlayOn.reachable(listed, home, home && answers)')])
task,home,tests,H=SETS[sys.argv[1]]
for name,f,a,b in H:
    if a: assert open(f).read().count(a)==1,(name,open(f).read().count(a))
if sys.argv[-1]=='look': sys.exit(print('all found'))
for n,(name,f,a,b) in enumerate(H):
    s=open(f).read()
    if a: open(f,'w').write(s.replace(a,b))
    shutil.rmtree(home+'/build/test-results',ignore_errors=True)
    try:
        p=subprocess.run(['./gradlew',task,'--rerun']+[x for t in tests for x in ('--tests',t)],capture_output=True,text=True,timeout=900 if n==0 else 420)
    except subprocess.TimeoutExpired:
        print('HOLE |',name,'| HUNG, so it was noticed' if n else '| HUNG with nothing planted',flush=True); open(f,'w').write(s); subprocess.run(['pkill','-9','java']); continue
    cases=[c for x in glob.glob(home+'/build/test-results/**/*.xml',recursive=True) for c in E.parse(x).getroot().iter('testcase')]
    red=[c.get('name')+' ('+(c.find('failure').get('message') or '')[:160].replace('\n',' ')+')' for c in cases if c.findall('failure')]
    print('HOLE |',name,'| ran',len(cases),'|',('SEEN by '+' ; '.join(red)) if red else 'ALL GREEN' if cases and p.returncode==0 else 'BROKEN '+(p.stdout+p.stderr)[-900:],flush=True)
    open(f,'w').write(s)
    if n==0 and (red or p.returncode): sys.exit('red with nothing planted, so the rest would say nothing')
