import glob,shutil,subprocess,sys,xml.etree.ElementTree as E
C='cli/src/main/kotlin/com/dewijones92/totum/cli/serve/'
D=C+'targets/TargetDeck.kt'; T=C+'tv/'; P='server/totum-auth/server.py'
H=[
('r4-2 the start throws and stops the queue',T+'FarTvControl.kt','throw CannotBeSent(NOT_FROM_THE_PI)','error(NOT_FROM_THE_PI)'),
('r4-3 another sound starts from the guess',D,'if (player.outOfTouch) keptPlace() else positionNow()','positionNow()'),
]
part=int(sys.argv[1])
for n,(name,f,a,b) in enumerate(H):
    if n%2!=part: continue
    s=open(f).read(); assert s.count(a)==1,(name,s.count(a))
    open(f,'w').write(s.replace(a,b))
    if f==P:
        p=subprocess.run(['python3','server/totum-auth/server_test.py'],capture_output=True,text=True)
        red=[l for l in p.stderr.splitlines() if l.startswith(('FAIL','ERROR'))]
        built=True
    else:
        shutil.rmtree('cli/build/test-results',ignore_errors=True)
        p=subprocess.run(['./gradlew',':cli:test','--tests','*serve.tv.*','--tests','*TargetDeckOutOfTouchTest','--tests','*TargetDeckStopTimerTest','--tests','*TargetDecksTest'],capture_output=True,text=True)
        built='compileKotlin FAILED' not in p.stdout+p.stderr and 'compileTestKotlin FAILED' not in p.stdout+p.stderr
        red=[c.get('name') for x in glob.glob('cli/build/test-results/**/*.xml',recursive=True) for c in E.parse(x).getroot().iter('testcase') if c.findall('failure')]
    print('HOLE |',name,'|',('SEEN by '+' ; '.join(red)) if red and built else 'NOT SEEN '+(p.stdout+p.stderr)[-700:],flush=True)
    open(f,'w').write(s)
