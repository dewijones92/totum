def cut(path, old, new):
    text = open(path, encoding="utf-8").read()
    assert text.count(old) == 1, (path, text.count(old))
    open(path, "w", encoding="utf-8").write(text.replace(old, new))


APP = "app/src/main/java/com/dewijones92/totum/"
cut(APP + "queue/PlaybackQueue.kt", "it.itemId == id && !it.hasEnded }", "it.itemId == id }")
cut(
    APP + "ui/player/WatchViewModel.kt",
    "if (noScreen == null) changePlayingMode() else queue.announce(QueueNotice.NoScreenThere(noScreen))",
    "if (noScreen == null) changePlayingMode() else changePlayingMode()",
)
