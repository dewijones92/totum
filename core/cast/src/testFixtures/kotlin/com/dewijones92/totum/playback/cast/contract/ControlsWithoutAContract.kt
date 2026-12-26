package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile

public object ControlsWithoutAContract {

    public fun among(oneOfTheControls: Class<*>, oneOfTheContracts: Class<*>): List<String> {
        val covered = realOnesBeside(oneOfTheContracts, CastControlContract::class.java)
            .map { (it.getDeclaredConstructor().newInstance() as CastControlContract).covers.name }
            .toSet()
        return realOnesBeside(oneOfTheControls, CastControl::class.java)
            .map { it.name }
            .filter { it !in covered }
            .sorted()
    }

    private fun realOnesBeside(one: Class<*>, kind: Class<*>): List<Class<*>> =
        classNamesBeside(one)
            .map { Class.forName(it, false, one.classLoader) }
            .filter { kind.isAssignableFrom(it) && !it.isInterface && !Modifier.isAbstract(it.modifiers) }

    private fun classNamesBeside(one: Class<*>): List<String> {
        val home = File(one.protectionDomain.codeSource.location.toURI())
        val files = if (home.isDirectory) {
            home.walkTopDown().filter { it.isFile }.map { it.relativeTo(home).invariantSeparatorsPath }.toList()
        } else {
            JarFile(home).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        }
        return files.filter { it.endsWith(CLASS) && !it.startsWith("META-INF/") && !it.endsWith("module-info.class") }
            .map { it.removeSuffix(CLASS).replace('/', '.') }
    }

    private const val CLASS = ".class"
}
