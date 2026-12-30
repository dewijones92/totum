#!/bin/sh
P=com.dewijones92.totum.ui
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=$P.AnEffectThatComesBackFromAWorkerTest,$P.WithTheOldRuleTest
R=$?
python3 - <<'P2'
import glob, xml.etree.ElementTree as X
for f in glob.glob('app/build/outputs/androidTest-results/**/*.xml', recursive=True):
    for c in X.parse(f).getroot().iter('testcase'):
        bad = c.find('failure')
        print('RESULT', c.get('classname').split('.')[-1], c.get('name'), c.get('time'), 'RED ' + (bad.text or '')[:400].replace('\n', ' | ') if bad is not None else 'GREEN')
P2
grep -rhm3 'must have a looper' app/build/outputs/androidTest-results | head -5
exit $R
