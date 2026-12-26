p = "cli/src/main/kotlin/com/dewijones92/totum/cli/serve/targets/TargetDeck.kt"
s = open(p, encoding="utf-8").read()
assert s.count("        movedOn.soughtTo(ms)\n") == 1
open(p, "w", encoding="utf-8").write(s.replace("        movedOn.soughtTo(ms)\n", ""))
