import re
p='lib/common/src/main/kotlin/com/dewijones92/totum/common/OutsideProgram.kt'
s=open(p).read()
a=s.index('        val out = Files.createTempFile'); b=s.index('    private fun finishes(')
s=s[:a]+'''        val process = ProcessBuilder(command).directory(directory).redirectErrorStream(errorsInOutput).start()
        if (input != null) feed(process, input)
        val said = process.inputStream.readBytes()
        val wrong = process.errorStream.bufferedReader().readText()
        val finished = process.waitFor(limitMs, TimeUnit.MILLISECONDS)
        if (!finished) process.destroyForcibly()
        return ProgramEnd(if (finished) process.exitValue() else null, !finished, "exit", said, wrong)
    }

'''+s[b:]
open(p,'w').write(s)
