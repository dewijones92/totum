import pathlib, shutil
shutil.copy("scratch/OldRecorderActivity.kt", "app/src/main/java/com/dewijones92/totum/recorder/OldRecorderActivity.kt")
shutil.copy("scratch/RaceTest.kt", "app/src/androidTest/java/com/dewijones92/totum/recorder/RaceTest.kt")
f = pathlib.Path("app/src/main/AndroidManifest.xml"); s = f.read_text()
i = s.index('<activity\n            android:name=".recorder.RecorderActivity"'); j = s.index("/>", i) + 2
block = s[i:j]
assert block.count("<activity") == 1 and "Translucent" in block
f.write_text(s[:j] + "\n        " + block.replace(".RecorderActivity", ".OldRecorderActivity") + s[j:])
