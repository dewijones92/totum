package com.dewijones92.totum.browser

import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.text.Normalizer

public object HomeAddress {
    public fun isHome(host: String?): Boolean {
        val name = Normalizer.normalize(host.orEmpty(), Normalizer.Form.NFKC)
            .replace('\u3002', '.')
            .removeSurrounding("[", "]")
            .removeSuffix(".")
            .lowercase()
        return when {
            name.isEmpty() -> true
            ':' in name -> isHomeV6(name)
            endsInANumber(name) -> isHomeV4(name)
            else -> isHomeName(name)
        }
    }

    private fun isHomeName(name: String): Boolean =
        '.' !in name || HOME_ENDINGS.any { name.endsWith(it) }

    internal fun endsInANumber(name: String): Boolean {
        val last = name.substringAfterLast('.')
        return last.isNotEmpty() && (last.all { it in '0'..'9' } || HEX.matches(last))
    }

    private fun isHomeV4(name: String): Boolean {
        val parts = name.split('.')
        val bytes = parts.mapNotNull { part -> part.toIntOrNull()?.takeIf { it in 0..BYTE && it.toString() == part } }
        return parts.size != V4_PARTS || bytes.size != V4_PARTS || isHomeV4(bytes)
    }

    private fun isHomeV4(bytes: List<Int>): Boolean {
        val number = bytes.fold(0L) { sum, byte -> sum * (BYTE + 1) + byte }
        return NOT_PUBLIC_V4.any { (start, bits) -> number shr (V4_BITS - bits) == start shr (V4_BITS - bits) }
    }

    private fun isHomeV6(name: String): Boolean {
        val address = try {
            InetAddress.getByName(name.substringBefore('%'))
        } catch (_: UnknownHostException) {
            return true
        }
        val bytes = address.address.map { it.toInt() and BYTE }
        return if (address is Inet4Address) isHomeV4(bytes) else !isPublicV6(bytes)
    }

    private fun isPublicV6(bytes: List<Int>): Boolean {
        val first = bytes[0] * (BYTE + 1) + bytes[1]
        val second = bytes[2] * (BYTE + 1) + bytes[3]
        return first in PUBLIC_V6 && first != TUNNEL_6TO4 && !(first == PUBLIC_V6.first + 1 && second in SPECIAL_2001)
    }

    private const val BYTE = 0xFF
    private const val V4_PARTS = 4
    private const val V4_BITS = 32
    private const val TUNNEL_6TO4 = 0x2002
    private val PUBLIC_V6 = 0x2000..0x3FFF
    private val SPECIAL_2001 = setOf(0x0000, 0x0DB8)
    private val HEX = Regex("0x[0-9a-f]*")
    private val HOME_ENDINGS =
        listOf(".localhost", ".local", ".lan", ".home", ".home.arpa", ".internal", ".intranet", ".private", ".corp")
    private val NOT_PUBLIC_V4: List<Pair<Long, Int>> = listOf(
        0x00000000L to 8,
        0x0A000000L to 8,
        0x64400000L to 10,
        0x7F000000L to 8,
        0xA9FE0000L to 16,
        0xAC100000L to 12,
        0xC0000000L to 24,
        0xC0000200L to 24,
        0xC0A80000L to 16,
        0xC6120000L to 15,
        0xC6336400L to 24,
        0xCB007100L to 24,
        0xE0000000L to 3,
    )
}
