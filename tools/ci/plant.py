"""Takes the cures of the first review out again: `plant.py one`, then `plant.py two`."""
import pathlib,sys
def sub(p,a,b):
    f=pathlib.Path(p);t=f.read_text();assert t.count(a)==1,(p,a,t.count(a));f.write_text(t.replace(a,b))
D='core/data/src/main/kotlin/com/dewijones92/totum/data/'
A='app/src/main/java/com/dewijones92/totum/ui/'
failed='if (tracksFor(id).isEmpty()) CaptionsKept.NOT_FETCHED else CaptionsKept.AS_BEFORE'
if sys.argv[1]=='one':
    sub(D+'download/CaptionsOfDownloads.kt','mayLookUp = captions == CopyCaptions.MISSING || !copy.audioOnly','mayLookUp = !copy.audioOnly')
    sub(D+'download/CaptionsOfDownloads.kt','if (before == CopyCaptions.MISSING) before else CopyCaptions.OWED','before')
    sub(D+'download/DownloadedCaptions.kt',failed,'CaptionsKept.NOT_FETCHED')
    sub(D+'transcript/TranscriptLoader.kt','transcriptsOf(feedUrl)?.let { ListedTranscripts(episodeId in it, it[episodeId].orEmpty()) }','transcriptsOf(feedUrl)?.get(episodeId)?.let { ListedTranscripts(true, it) }')
    sub(A+'channel/ChannelViewModel.kt','source.atChannelId(idOnceLookedUp("subscribe"))','source.atChannelId(knownId)')
    sub(A+'player/AccountMark.kt','        _shown.value = target\n        return { taken ->\n            video.unanswered--\n','        val before = _shown.value\n        _shown.value = target\n        return { taken ->\n            video.unanswered--\n            if (!taken && _shown.value == target) video.known = before\n')
else:
    sub(D+'download/DownloadedCaptions.kt','                        CaptionsKept.NOT_FETCHED\n','                        '+failed+'\n')
    sub(D+'download/DownloadFactsBook.kt','known?.copyHeld?.captions ?: known?.captions','known?.captions')
