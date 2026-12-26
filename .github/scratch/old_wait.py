p='app/src/main/java/com/dewijones92/totum/cast/NearbySends.kt'
s=open(p,encoding='utf-8').read()
def r(a,b):
    global s
    assert s.count(a)==1,a
    s=s.replace(a,b)
r('        stopWaiting("\\"${device.name}\\" was chosen")\n','')
r('        stopWaiting(why)\n','')
r('sending?.takeIf { it.device.id == device.id }?.item','null')
a=s.index('        val end = ends.first()'); b=s.index('    @Synchronized\n    private fun stillWaiting')
s=s[:a]+'''        val connected = kotlinx.coroutines.withTimeoutOrNull(6_000L) { ends.first { it == End.CONNECTED } }
        if (connected != null && playback.nearbyProblem.value == null) play(send.item)
    }

'''+s[b:]
open(p,'w',encoding='utf-8').write(s)
p='core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast/ConnectAttempts.kt'
s=open(p,encoding='utf-8').read()
r('scope.launch { endWhenTooSlow(mine, onFailed) }','scope.launch { }')
open(p,'w',encoding='utf-8').write(s)
