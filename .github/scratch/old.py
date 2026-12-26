def r(p,a,b):
    s=open(p,encoding='utf-8').read()
    assert s.count(a)==1,a
    open(p,'w',encoding='utf-8').write(s.replace(a,b))
r('cli/src/main/kotlin/com/dewijones92/totum/cli/serve/targets/TargetDeck.kt','startPlaces.onItem == again && !brokeOffThere)','startPlaces.onItem == again)')
r('core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast/NearbyPlace.kt','!tellsNoPlace && !latest.isOwnGuess && ','!tellsNoPlace && ')
