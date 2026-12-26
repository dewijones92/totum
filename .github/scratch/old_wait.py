def r(a,b):
    global s
    assert s.count(a)==1,a
    s=s.replace(a,b)
p='core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast/NearbyPlace.kt'
s=open(p,encoding='utf-8').read()
r('if (!latest.isOwnGuess) {','if (true) {')
open(p,'w',encoding='utf-8').write(s)
p='app/src/main/java/com/dewijones92/totum/cast/NearbyDeviceController.kt'
s=open(p,encoding='utf-8').read()
r('sends.waitingFor(it) ?: chromecasts.waitingFor(it.name, it.routeId)','sends.waitingFor(it)')
open(p,'w',encoding='utf-8').write(s)
