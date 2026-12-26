p = 'app/src/main/java/com/dewijones92/totum/queue/PictureRule.kt'
s = open(p, encoding='utf-8').read()
a = '            there == null -> onThePhone(item)\n'
assert s.count(a) == 1
open(p, 'w', encoding='utf-8').write(s.replace(a, '            there == null || true -> onThePhone(item)\n'))
