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
p='core/cast/src/main/kotlin/com/dewijones92/totum/playback/cast/airplay/AirPlayControl.kt'
s=open(p,encoding='utf-8').read()
r('val playsWithoutALength = rate > 0.0 && positionSec > 0.0','val playsWithoutALength = false')
r('            val over = v1WasAtItsEnd(askedAt)\n','            val over = v1WasAtItsEnd(askedAt - 1_000_000L)\n')
open(p,'w',encoding='utf-8').write(s)
p='core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast/NearbyPlace.kt'
s=open(p,encoding='utf-8').read()
r('get() = !hasMoved && playedMs > SETTLES_MS','get() = false')
r('get() = !hasMoved && (playedMs > SETTLES_MS || isShortOfWhatWasAsked(firstToldMs))','get() = false')
open(p,'w',encoding='utf-8').write(s)
p='app/src/main/java/com/dewijones92/totum/cast/NearbyDeviceController.kt'
s=open(p,encoding='utf-8').read()
r('pendingItem ?: options.firstNotNullOfOrNull(sends::waitingFor)','pendingItem')
open(p,'w',encoding='utf-8').write(s)
