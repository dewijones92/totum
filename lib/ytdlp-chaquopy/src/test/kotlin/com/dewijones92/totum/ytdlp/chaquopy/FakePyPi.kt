package com.dewijones92.totum.ytdlp.chaquopy

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class FakePyPi(
    val ytDlpVersion: String = "2026.12.6",
    val ytDlpRequiresSolver: String? = "0.9.0",
    val solvers: Map<String, String> = mapOf("0.9.0" to "0.9.0"),
    val reachable: Boolean = true,
) {
    val requested = mutableListOf<String>()

    val ytDlpWheel: ByteArray = buildYtDlpWheel(ytDlpRequiresSolver)

    fun client(): OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor(::answer)).build()

    fun downloads(): List<String> = requested.filter { it.endsWith(".whl") }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        requested += url
        val body: ByteArray? = when {
            !reachable -> null
            url == PyPiYtDlp.JSON_URL -> projectJson("yt-dlp", ytDlpVersion, ytDlpWheel).toByteArray()
            url == wheelUrl("yt_dlp", ytDlpVersion) -> ytDlpWheel
            url.startsWith(EJS_JSON_PREFIX) -> solverJson(url.removePrefix(EJS_JSON_PREFIX).removeSuffix("/json"))
            url.startsWith(EJS_WHEEL_PREFIX) -> solverWheel(url)
            else -> null
        }
        return respond(request, body)
    }

    private fun solverJson(requested: String): ByteArray? {
        val served = solvers[requested] ?: return null
        return projectJson("yt-dlp-ejs", served, solverWheelBytes(served)).toByteArray()
    }

    private fun solverWheel(url: String): ByteArray? {
        val version = url.removePrefix(EJS_WHEEL_PREFIX).removeSuffix("-py3-none-any.whl")
        return solvers.values.firstOrNull { it == version }?.let(::solverWheelBytes)
    }

    private fun respond(request: Request, body: ByteArray?): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(if (body == null) NOT_FOUND else OK)
            .message(if (body == null) "Not Found" else "OK")
            .body((body ?: ByteArray(0)).toResponseBody())
            .build()

    companion object {
        const val OK = 200
        const val NOT_FOUND = 404
        const val EJS_JSON_PREFIX = "https://pypi.org/pypi/yt-dlp-ejs/"
        const val EJS_WHEEL_PREFIX = "https://files.example/yt_dlp_ejs-"

        fun wheelUrl(project: String, version: String) = "https://files.example/$project-$version-py3-none-any.whl"

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun solverWheelBytes(version: String): ByteArray = zip(
            "yt_dlp_ejs/_version.py" to "version = '$version'\n",
            "yt_dlp_ejs/__init__.py" to "from yt_dlp_ejs._version import version\n",
        )

        fun buildYtDlpWheel(requiresSolver: String?): ByteArray = zip(
            "yt_dlp/__init__.py" to "",
            *(
                requiresSolver?.let {
                    arrayOf(
                        "yt_dlp/extractor/youtube/jsc/_builtin/vendor/_info.py" to "VERSION = '$it'\nHASHES = {}\n",
                    )
                } ?: emptyArray()
                ),
        )

        fun zip(vararg entries: Pair<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for ((name, content) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }

        private fun projectJson(project: String, version: String, wheel: ByteArray): String {
            val file = wheelUrl(project.replace('-', '_'), version)
            return """
                {"info": {"version": "$version"},
                 "urls": [{"packagetype": "bdist_wheel", "filename": "${file.substringAfterLast('/')}",
                           "url": "$file", "digests": {"sha256": "${sha256(wheel)}"}}]}
            """.trimIndent()
        }
    }
}
