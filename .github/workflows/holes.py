import glob, shutil, subprocess, sys, xml.etree.ElementTree as E
K='core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/tv/'; C='cli/src/main/kotlin/com/dewijones92/totum/cli/serve/cast/'
V=K+'TvVisits.kt'; O=K+'TvPort.kt'; S=K+'PairedTvs.kt'; U=K+'TotumTvControl.kt'; R=K+'TvReceiver.kt'; P=C+'ChromecastPlayer.kt'; T=C+'PiCastTvs.kt'
SETS={'core':(':core:cast:test','core/cast',['*AVisitedTvForgetsTest','*TvPortTest','*TvVisitTest','*OtherAppsPlayHereTest'],[
   ('nothing planted',S,'',''),
   ('the 24 hours begin with the answer',S,'PairedTv(tv.secret, tv.stay, said = choice)','PairedTv(tv.secret, choice.from(clock()))'),
   ('the phone never notes that the TV heard it',U,'                paired.heard(tvId, whose)\n',''),
   ('an answer the TV has not heard is not said',U,'paired.choiceFor(tvId)','paired.stayOf(tvId)?.choice'),
   ('a wrong clock says not paired',O,'if (phone == null) TvRefusal.NOT_PAIRED else TvRefusal.TOO_LATE','TvRefusal.NOT_PAIRED'),
   ('a wrong clock lets a call in',O,'!numbers.use(once) || phone.isTooEarly','!numbers.use(once)'),
   ('only connected counts as use',V,'if (session.asked.getAndSet(false) || playing)','if (session.asked.getAndSet(false) || !playing || playing)'),
   ('pressing something is no use',V,'if (session.asked.getAndSet(false) || playing)','if (playing)'),
   ('playing is no use',V,'if (session.asked.getAndSet(false) || playing)','if (session.asked.getAndSet(false))'),
   ('the last minutes are not noted',V,'atLeastMs = 1)','atLeastMs = NOTES_USE_MS)'),
   ('forgetting everything leaves the other apps',R,'        others.forgetAll()\n','')]),
 'cli':(':cli:test','cli',['*PiCastTvsTest','*ChromecastPlayerTest'],[
   ('nothing planted',P,'',''),
   ('a missed start takes the place of the note',P,'tv.startMissed = startedFromTheBeginning(label, sourceMs(tvMs))','tv.note = startedFromTheBeginning(label, sourceMs(tvMs))'),
   ('a missed start is a trouble, so a good fetch wipes it',P,'tv.startMissed = startedFromTheBeginning(label, sourceMs(tvMs))','tv.trouble = startedFromTheBeginning(label, sourceMs(tvMs))'),
   ('a jump does not remove it',P,'        tv.startMissed = null\n        control.seek','        control.seek'),
   ('a jump removes the note too',P,'        tv.startMissed = null\n        control.seek','        tv.startMissed = null\n        tv.note = null\n        control.seek'),
   ('it outlives its item',P,'        tv.note = null\n        tv.startMissed = null\n','        tv.note = null\n'),
   ('the note is said first',T,'trouble ?: startMissed ?: note','trouble ?: note ?: startMissed')])}
task,home,tests,H=SETS[sys.argv[1]]
for name,f,a,b in H:
    if a: assert open(f).read().count(a)==1,(name,open(f).read().count(a))
if sys.argv[-1]=='look': sys.exit(print('all found'))
for n,(name,f,a,b) in enumerate(H):
    s=open(f).read()
    if a: open(f,'w').write(s.replace(a,b))
    shutil.rmtree(home+'/build/test-results',ignore_errors=True)
    p=subprocess.run(['./gradlew',task,'--rerun']+[x for t in tests for x in ('--tests',t)],capture_output=True,text=True)
    cases=[c for x in glob.glob(home+'/build/test-results/**/*.xml',recursive=True) for c in E.parse(x).getroot().iter('testcase')]
    red=[c.get('name')+' ('+(c.find('failure').get('message') or '')[:160].replace('\n',' ')+')' for c in cases if c.findall('failure')]
    print('HOLE |',name,'| ran',len(cases),'|',('SEEN by '+' ; '.join(red)) if red else 'ALL GREEN' if cases and p.returncode==0 else 'BROKEN '+(p.stdout+p.stderr)[-900:],flush=True)
    open(f,'w').write(s)
    if n==0 and (red or p.returncode): sys.exit('red with nothing planted, so the rest would say nothing')
