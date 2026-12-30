"""Puts the old faults back, one for each cure. Then says whether the new tests saw them."""
import glob, re, subprocess, sys
import xml.etree.ElementTree as ET
def main_s(*paths):
    for p in paths:
        open(p, 'w').write(subprocess.run(['git', 'show', 'origin/main:' + p], check=True, capture_output=True, text=True).stdout)
def sub(p, a, b):
    s = open(p).read(); assert s.count(a) == 1, (p, a, s.count(a)); open(p, 'w').write(s.replace(a, b))
APP = 'app/src/main/java/com/dewijones92/totum/'
def jvm():
    main_s(APP+'queue/RandomStarts.kt', APP+'queue/GroupDownloads.kt', APP+'downloads/home/HomeAhead.kt', APP+'music/AlbumYears.kt',
           APP+'music/RadioStation.kt', APP+'uploads/NewUploadsWiring.kt', APP+'kept/KeptFacts.kt',
           'core/data/src/main/kotlin/com/dewijones92/totum/data/phone/ImportedPhoneMedia.kt',
           'core/data/src/main/kotlin/com/dewijones92/totum/data/words/SongWordsFinder.kt',
           'core/data/src/main/kotlin/com/dewijones92/totum/data/transcript/Transcript.kt',
           'core/data/src/main/kotlin/com/dewijones92/totum/data/audiobook/ArchiveItemParser.kt',
           'core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/SubtitleFiles.kt',
           'cli/src/main/kotlin/com/dewijones92/totum/cli/serve/HomeRoutes.kt',
           'cli/src/main/kotlin/com/dewijones92/totum/cli/serve/cast/LiveHls.kt')
    e = 'core/domain/src/main/kotlin/com/dewijones92/totum/domain/EpisodeCode.kt'
    sub(e, ' ?: SEASON_THEN_EPISODE.find(name)', '')
    sub('core/data/src/main/kotlin/com/dewijones92/totum/data/torrent/ReleaseName.kt', 'val mark = episodeMarkAfterTitle(name) ?: return name', 'val mark = episodeMarkAfterTitle("") ?: return name')
def phone():
    sub(APP+'playback/ShortSound.kt', '.onFailure { player.release() }', '')
    sub(APP+'ui/common/AddByAddressDialog.kt', ', imeAction = ImeAction.Done', '')
EXPECT = {
    'jvm': ['SmallFilesAreKeptSafelyTest', 'ImportedPhoneMediaTest', 'SongWordsFinderTest', 'EveryReaderFindsTheSameEpisodeTest', 'EpisodeCodeTest',
            'TranscriptParserTest', 'ArchiveBooksTest', 'SubtitlesAsSubRipTest', 'HomeRoutesTest', 'YtDlpLiveHlsTest',
            'OutsideProgramTest', 'AStuckProgramHoldsNothingUpTest'],
    'phone': ['ShortSoundTest', 'AddByAddressDialogTest'],
}
def judge(kind):
    red = {}
    for f in glob.glob('**/build/**/TEST-*.xml', recursive=True):
        for c in ET.parse(f).getroot().iter('testcase'):
            bad = c.find('failure')
            if bad is not None:
                red.setdefault(c.get('classname').split('.')[-1], []).append((c.get('name'), (bad.get('message') or bad.text or '')[:160].replace('\n', ' ')))
    for k, v in sorted(red.items()):
        for n, m in v: print(f'RED {k}: {n}: {m}')
    missing = [x for x in EXPECT[kind] if x not in red]
    print('not red, and should be:', missing); sys.exit(1 if missing else 0)
if sys.argv[1] == 'judge': judge(sys.argv[2])
else: {'jvm': jvm, 'phone': phone}[sys.argv[1]]()
